import "dart:convert";
import "client.dart";
import "read_mapping.dart";

// 화면용 Deal과 분리한 불변 원본. 금액은 Web에서도 정확한 10진 문자열로 유지한다.
class TransferOriginal {
  final String requestNo, requestType, amount;
  final int accountId;
  final String? toAccountNo, depositReference;
  late final String jsonBody = _encode();

  TransferOriginal(
      {required this.requestNo,
      required this.accountId,
      required this.requestType,
      required this.amount,
      this.toAccountNo,
      this.depositReference}) {
    validateRequestNo(requestNo);
    if (apiInt(accountId) <= 0)
      throw ApiError('INVALID_ACCOUNT_ID', '계좌 ID를 확인해 주세요');
    if (!RegExp(r'^[1-9][0-9]{0,17}$').hasMatch(amount)) {
      throw ApiError('INVALID_AMOUNT', '금액은 1원 이상 18자리 이하 정수여야 합니다');
    }
    if (!['입금', '출금', '이체'].contains(requestType)) {
      throw ApiError('INVALID_REQUEST_TYPE', '거래 유형을 확인해 주세요');
    }
    if (requestType == '이체'
        ? toAccountNo == null ||
            toAccountNo!.trim().isEmpty ||
            toAccountNo != toAccountNo!.trim()
        : toAccountNo != null) {
      throw ApiError('INVALID_TO_ACCOUNT_NO', '이체의 수신 계좌를 확인해 주세요');
    }
    if (requestType == '입금'
        ? depositReference != null &&
            (depositReference!.isEmpty ||
                depositReference!.length > 100 ||
                depositReference != depositReference!.trim())
        : depositReference != null) {
      throw ApiError('INVALID_INPUT', '입금 승인 참조 계약을 확인해 주세요');
    }
  }

  String _encode() {
    // amount를 double/int로 바꾸거나 문자열 JSON 값으로 보내지 않는다.
    final fields = <String, Object>{
      'requestNo': requestNo,
      'accountId': accountId,
      'requestType': requestType
    };
    if (toAccountNo != null) fields['toAccountNo'] = toAccountNo!;
    if (depositReference != null)
      fields['depositReference'] = depositReference!;
    final prefix = jsonEncode(fields);
    return '${prefix.substring(0, prefix.length - 1)},"amount":$amount}';
  }

  bool sameContent(TransferOriginal other) =>
      accountId == other.accountId &&
      requestType == other.requestType &&
      amount == other.amount &&
      toAccountNo == other.toAccountNo &&
      depositReference == other.depositReference;
}

void validateRequestNo(String value) {
  if (value.isEmpty || value.length > 30 || value != value.trim()) {
    throw ApiError('INVALID_REQUEST_NO', '원래 요청번호를 확인해 주세요');
  }
}

enum TransferIssue {
  none,
  processing,
  uncertain,
  queryFailed,
  authentication,
  validation,
  business,
  conflict,
  mismatch,
  storage,
  blocked,
  accountPassword,
  accountLocked,
  accountAuthUnavailable,
  accountAuthBusy
}

class TransferReceipt {
  final String requestNo, status;
  final String? resultTxNo;
  final DateTime createdAt;
  final DateTime? processedAt;
  // 처리중일 때 서버가 알려 주는 할 일 : PASSWORD 비밀번호·취소 , RESUME 이어서 진행 , REVIEW 확인 대기 , CHECK 은행 결과 확인
  final String nextAction;
  TransferReceipt._(this.requestNo, this.status, this.resultTxNo,
      this.createdAt, this.processedAt, this.nextAction);

  factory TransferReceipt.fromApi(dynamic data, String expectedRequestNo) {
    final row = apiMap(data);
    final status = apiText(row['status']);
    final request = apiText(row['requestNo']);
    final tx = optionalText(row['resultTxNo']);
    final created = apiDate(row['createdAt']);
    final processed =
        row['processedAt'] == null ? null : apiDate(row['processedAt']);
    if (request != expectedRequestNo ||
        !['처리중', '완료', '거절'].contains(status) ||
        (status == '완료' && tx.isEmpty) ||
        (status != '완료' && tx.isNotEmpty) ||
        (status == '처리중' ? processed != null : processed == null) ||
        (processed != null && processed.isBefore(created))) {
      throw ApiError('INVALID_RESPONSE', '거래 결과 응답을 확인할 수 없습니다');
    }
    return TransferReceipt._(
        request, status, tx.isEmpty ? null : tx, created, processed,
        status == '처리중' ? optionalText(row['nextAction']) : '');
  }
  bool get isFinal => status == '완료' || status == '거절';
}

class TransferAttempt {
  final String owner, requestNo;
  final int accountId;
  final TransferOriginal? original;
  final TransferReceipt? receipt;
  final bool attempted, recoveryBlocked, passwordRequired;
  final TransferIssue issue;
  final String code, message;
  const TransferAttempt(
      {required this.owner,
      required this.requestNo,
      required this.accountId,
      this.original,
      this.receipt,
      this.attempted = false,
      this.recoveryBlocked = false,
      this.passwordRequired = false,
      this.issue = TransferIssue.none,
      this.code = '',
      this.message = ''});
  bool get isFinal => receipt?.isFinal == true;
  bool get notAccepted => !attempted &&
      (code == 'TRANSFER_STORE_NOT_READY' || code == 'CORE_NOT_CONNECTED' ||
          original?.requestType == '이체' && isPreflightError);
  bool get isPreflightError =>
      const ['FDS_PENDING', 'FDS_UNAVAILABLE', 'FDS_HELD'].contains(code);
  bool get accountAuthenticationFailed => const [
        TransferIssue.accountPassword,
        TransferIssue.accountLocked,
        TransferIssue.accountAuthUnavailable,
        TransferIssue.accountAuthBusy
      ].contains(issue);
  String get status => receipt?.status ?? '처리중';

  TransferAttempt update(
          {TransferReceipt? receipt,
          bool? attempted,
          bool? recoveryBlocked,
          bool? passwordRequired,
          TransferIssue? issue,
          String? code,
          String? message}) =>
      TransferAttempt(
          owner: owner,
          requestNo: requestNo,
          accountId: accountId,
          original: original,
          receipt: receipt ?? this.receipt,
          attempted: attempted ?? this.attempted,
          recoveryBlocked: recoveryBlocked ?? this.recoveryBlocked,
          passwordRequired: passwordRequired ?? this.passwordRequired,
          issue: issue ?? this.issue,
          code: code ?? this.code,
          message: message ?? this.message);
}

// SharedPreferences에는 금융 원본/승인 참조/요청번호를 기록하지 않는다.
// 향후 보안 저장 어댑터는 암호화·키 관리·백업·회원별 격리 정책을 먼저 확정해야 한다.
abstract interface class TransferRecoveryStore {
  bool get securePersistenceAvailable;
  Future<TransferAttempt?> read(String owner, String requestNo);
  Future<List<TransferAttempt>> list(String owner);
  Future<bool> belongsToAnotherOwner(String owner, String requestNo);
  Future<void> save(TransferAttempt attempt);
}

class MemoryTransferRecoveryStore implements TransferRecoveryStore {
  final Map<String, Map<String, TransferAttempt>> _members = {};
  @override
  bool get securePersistenceAvailable => false;
  @override
  Future<TransferAttempt?> read(String owner, String requestNo) async =>
      _members[owner]?[requestNo];
  @override
  Future<List<TransferAttempt>> list(String owner) async =>
      _members[owner]?.values.toList() ?? [];
  @override
  Future<bool> belongsToAnotherOwner(String owner, String requestNo) async =>
      _members.entries.any(
          (entry) => entry.key != owner && entry.value.containsKey(requestNo));
  @override
  Future<void> save(TransferAttempt attempt) async {
    if (attempt.original != null &&
        (attempt.original!.requestNo != attempt.requestNo ||
            attempt.original!.accountId != attempt.accountId)) {
      throw ApiError('REQUEST_CONFLICT', '요청 식별자와 최초 원본이 일치하지 않습니다');
    }
    final rows = _members.putIfAbsent(attempt.owner, () => {});
    final previous = rows[attempt.requestNo];
    if (previous?.original != null &&
        previous!.original!.jsonBody != attempt.original?.jsonBody) {
      throw ApiError('REQUEST_CONFLICT', '저장된 거래 원본은 변경할 수 없습니다');
    }
    if (previous?.isFinal == true &&
        (!attempt.isFinal ||
            previous!.receipt!.status != attempt.receipt!.status ||
            previous.receipt!.resultTxNo != attempt.receipt!.resultTxNo)) {
      throw ApiError('REQUEST_CONFLICT', '이미 확정된 결과는 덮어쓸 수 없습니다');
    }
    rows[attempt.requestNo] = attempt;
  }
}
