import "package:flutter/foundation.dart";
import "transfer_request.dart";
import "account_api.dart";
import "transfer_recovery.dart";
export "transfer_request.dart";
import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";
import "read_mapping.dart";

// 입금 , 출금 , 이체 요청
class TransferApi extends TransferRecovery {
  TransferApi({super.connection, super.store, super.queries, super.enableWrites});
  @visibleForTesting
  TransferApi.isolated(
      {required Client connection,
      required TransferRecoveryStore store,
      AccountApi? queries})
      : super.isolated(connection: connection, store: store, queries: queries);

  // 2. 보내기 : POST /api/customer/transfers
  //    type : 입금 , 출금 , 이체
  Future<Deal> send(
      {required Account account,
      required String type,
      required int amount,
      Receiver? to,
      String? accountPassword,
      String? depositReference,
      TransferAttempt? draft}) async {
    if (writesAllowed) {
      final original = await prepare(
          accountId: account.id,
          requestType: type,
          amount: apiInt(amount).toString(),
          toAccountNo: to?.no,
          depositReference: depositReference,
          draftRequestNo: draft?.requestNo);
      if (draft != null && original.requestNo != draft.requestNo) {
        throw ApiError('UNRESOLVED_TRANSACTION', '같은 계좌의 기존 요청을 먼저 확인해 주세요');
      }
      final result = original.attempted
          ? await recover(original.requestNo,
              accountId: account.id, accountPassword: accountPassword)
          : await submit(original, accountPassword: accountPassword);
      if (result.notAccepted) throw ApiError(result.code, result.message);
      if (result.accountAuthenticationFailed)
        throw ApiError(result.code, result.message);
      final context = Deal(
          accountId: account.id,
          ownerId: Session.customerId,
          accountNo: account.no,
          type: type == '이체' ? '이체출금' : type,
          name: dealName(type, to),
          otherNo: to?.no ?? '',
          amount: type == '입금' ? amount : -amount,
          status: '처리중',
          requestNo: original.requestNo,
          at: result.receipt?.createdAt ??
              DateTime.fromMillisecondsSinceEpoch(0));
      return result.status == '완료'
          ? refreshCompleted(result, context)
          : view(result, context);
    }
    if (account.readOnly || serverReads || !isExample) {
      throw ApiError("READ_ONLY", "조회 전용입니다. 실제 금융 거래는 아직 연결하지 않았습니다");
    }
    // 2-1. 답을 못 받아도 보여 줄 수 있게 거래를 먼저 만들어 둔다
    final Deal deal = Deal(
      accountNo: account.no,
      type: type == "이체" ? "이체출금" : type,
      name: dealName(type, to),
      otherNo: to == null ? "" : to.no,
      amount: type == "입금" ? amount : -amount,
      status: "처리중",
      requestNo: makeRequestNo(),
      at: Session.now(),
    );
    // 예시 거래는 기존 Sample 엔진만 사용한다. 실제 공통 요청은 prepare/submit 계약으로 분리한다.
    final Deal result = Sample.send(deal, account);
    Session.frozen = Sample.accounts[0].frozen;
    return result;
  }

  // 기존 M40 호출부 호환. 조회 오류를 거절로 바꾸거나 삼키지 않는다.
  Future<Deal> check(Deal deal) async {
    if (deal.accountId == null && isExample) return deal;
    if (deal.accountId == null || deal.requestNo.isEmpty) {
      throw ApiError("MISSING_REQUEST", "원래 계좌 ID와 요청번호가 필요합니다");
    }
    if (deal.ownerId != null && deal.ownerId != Session.customerId) {
      throw ApiError("MEMBER_MISMATCH", "현재 회원의 거래가 아닙니다");
    }
    final attempt = await lookup(deal.requestNo, accountId: deal.accountId!);
    if (attempt.issue == TransferIssue.queryFailed ||
        attempt.issue == TransferIssue.authentication ||
        attempt.issue == TransferIssue.conflict ||
        attempt.issue == TransferIssue.mismatch) {
      throw ApiError(attempt.code, attempt.message);
    }
    return attempt.status == "완료"
        ? refreshCompleted(attempt, deal)
        : view(attempt, deal);
  }

  // 거래 내역에 보일 이름
  String dealName(String type, Receiver? to) {
    if (to != null) {
      return to.name;
    }
    return type == "출금" ? "앱 출금" : type;
  }
}

final TransferApi transferApi = TransferApi(enableWrites: serverTransfers);
