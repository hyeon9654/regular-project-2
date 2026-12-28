import "../../api/client.dart";
import "../../data/session.dart";
import "../../api/transfer_api.dart";
import "../../common/buttons.dart";
import "../../common/format.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../money/deposit_result.dart";
import "../money/withdraw_result.dart";
import "../money/password_check.dart";
import "../transfer/transfer_result.dart";

// M40 거래 처리중
class PendingScreen extends StatefulWidget {
  final Deal deal;
  final TransferApi? api;
  final bool canBack; // 거래 내역에서 열었으면 true

  const PendingScreen(
      {super.key, required this.deal, this.canBack = false, this.api});

  @override
  State<PendingScreen> createState() {
    return _PendingScreenState();
  }
}

class _PendingScreenState extends State<PendingScreen> {
  bool checking = false;
  late Deal current;
  late final String? boundMember;
  TransferAttempt? attempt;
  String error = "";
  TransferApi get api => widget.api ?? transferApi;
  bool get example => widget.deal.accountId == null && isExample;
  bool get canView =>
      example || boundMember != null && Session.customerId == boundMember;

  @override
  void initState() {
    super.initState();
    current = widget.deal;
    boundMember = widget.deal.ownerId ?? Session.customerId;
    Session.authenticationChanges.addListener(authenticationChanged);
    if (!example && canView) loadOriginal().then((_) {
      // 거래 내역에서 열었으면 서버에 물어 지금 할 수 있는 일을 보여 준다.
      if (mounted && widget.canBack && attempt?.receipt == null) onCheck();
    });
  }

  void authenticationChanged() {
    if (mounted) setState(() {});
  }

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  Future<void> loadOriginal() async {
    try {
      final value = await api.stored(current.requestNo);
      if (mounted && canView)
        setState(() {
          attempt = value;
        });
    } on ApiError catch (e) {
      if (mounted)
        setState(() {
          error = e.message;
        });
    }
  }

  // GET과 POST 복구를 분리하고 중복 클릭을 차단한다.
  Future<void> onCheck({bool recover = false}) async {
    if (checking || !canView) return;
    setState(() {
      checking = true;
      error = "";
    });
    try {
      if (example) {
        await api.check(current);
        return;
      }
      if (current.accountId == null || current.requestNo.isEmpty) {
        throw ApiError("MISSING_REQUEST", "원래 요청번호와 계좌 ID가 필요합니다");
      }
      final result = recover
          ? await api.recover(current.requestNo, accountId: current.accountId!)
          : await api.lookup(current.requestNo, accountId: current.accountId!);
      if (!mounted || !canView) return;
      if (recover &&
          result.accountAuthenticationFailed &&
          result.passwordRequired) {
        await requestPassword();
        return;
      }
      final deal = result.status == "완료"
          ? await api.refreshCompleted(result, current)
          : api.view(result, current);
      if (!mounted || !canView) return;
      setState(() {
        attempt = result;
        current = deal;
      });
      if (result.isFinal) Go.only(context, resultOf(deal));
    } on ApiError catch (e) {
      if (recover &&
          e.code == 'ACCOUNT_PASSWORD_REQUIRED' &&
          mounted &&
          canView &&
          api.writesAllowed) {
        await requestPassword();
        return;
      }
      if (mounted)
        setState(() {
          error = e.message;
        });
    } finally {
      if (mounted)
        setState(() {
          checking = false;
        });
    }
  }

  // 서버가 알려 준 할 일 ( 알려 주지 않는 서버면 빈칸이라 예전 버튼이 나온다 )
  String get next => example || !api.writesAllowed || attempt?.isFinal == true
      ? "" : attempt?.receipt?.nextAction ?? "";

  // 은행 결과 확인 , 요청 취소
  Future<void> onFinish({required bool cancel}) async {
    if (checking || !canView) return;
    setState(() {
      checking = true;
      error = "";
    });
    try {
      final result = cancel
          ? await api.cancel(current.requestNo, accountId: current.accountId!)
          : await api.resume(current.requestNo, accountId: current.accountId!);
      if (!mounted || !canView) return;
      final deal = result.status == "완료"
          ? await api.refreshCompleted(result, current)
          : api.view(result, current);
      if (!mounted || !canView) return;
      setState(() {
        attempt = result;
        current = deal;
      });
      if (result.isFinal) Go.only(context, resultOf(deal));
    } on ApiError catch (e) {
      if (mounted) setState(() { error = e.message; });
    } finally {
      if (mounted) setState(() { checking = false; });
    }
  }

  Future<void> requestPassword() async {
    if (!mounted || !canView || !api.writesAllowed) return;
    final resuming = next.isNotEmpty;
    if (!resuming && current.type == '이체출금') {
      try {
        final original = await api.stored(current.requestNo);
        if (original == null) return;
        await api.preflight(original);
        if (!mounted || !canView || ModalRoute.of(context)?.isCurrent != true) return;
      } on ApiError catch (e) {
        if (mounted && canView) setState(() { error = e.message; });
        return;
      }
    }
    final account = Account(
        id: current.accountId!,
        no: current.accountNo,
        name: '계좌',
        balance: null,
        readOnly: true);
    await Go.to(
        context,
        PasswordCheckScreen(
            title: current.type == '이체출금' ? '이체' : current.type,
            account: account,
            exampleMode: false,
            onDone: (password) async {
              final result = resuming
                  ? await api.resume(current.requestNo,
                      accountId: current.accountId!, accountPassword: password)
                  : await api.recover(current.requestNo,
                      accountId: current.accountId!, accountPassword: password);
              if (!mounted || !canView) return;
              if (result.accountAuthenticationFailed)
                throw ApiError(result.code, result.message);
              final deal = result.status == '완료'
                  ? await api.refreshCompleted(result, current)
                  : api.view(result, current);
              if (!mounted || !canView) return;
              setState(() {
                attempt = result;
                current = deal;
              });
              if (result.isFinal) {
                Go.only(context, resultOf(deal));
              } else {
                Navigator.of(context).pop();
              }
            }));
  }

  // 거래 종류와 결과에 맞는 화면
  Widget resultOf(Deal deal) {
    final bool done = deal.status == "완료";
    if (deal.type == "입금") {
      return done
          ? DepositDoneScreen(deal: deal)
          : DepositFailScreen(deal: deal);
    }
    if (deal.type == "출금") {
      return done
          ? WithdrawDoneScreen(deal: deal)
          : WithdrawFailScreen(deal: deal);
    }
    return done
        ? TransferDoneScreen(deal: deal)
        : TransferFailScreen(deal: deal);
  }

  @override
  Widget build(BuildContext context) {
    final Deal deal = current;
    if (!canView) {
      return ResultScreen(
          kind: "go",
          title: "같은 회원으로 로그인해 주세요",
          text: "이전 회원의 거래 내용은 표시하지 않습니다",
          canBack: false,
          footer: AppButton("로그인", onTap: () {
            Go.logout(context);
          }));
    }
    // 이체출금은 화면에서 이체라고 부른다
    final String type = deal.type == "이체출금" ? "이체" : deal.type;
    final bool held = attempt?.code == "FDS_HELD" && attempt?.isFinal != true;
    return ResultScreen(
      kind: "go",
      title: held ? "거래가 보류됐어요" : "거래를 처리하고 있어요",
      text: "같은 거래를 다시 보내지 마세요",
      rows: [
        InfoRow("처리 상태",
            held ? "보류" : !example && attempt?.receipt == null ? "결과 미확정" : deal.status),
        InfoRow("거래 유형", type),
        InfoRow("$type 계좌", deal.accountNo),
        InfoRow("$type 금액", deal.money),
        InfoRow(
            "요청 일시",
            !example && deal.createdAt == null
                ? '-'
                : fullText(deal.createdAt ?? deal.at)),
        InfoRow("요청번호", deal.requestNo),
        if (attempt?.message.isNotEmpty == true)
          InfoRow(
              attempt?.issue == TransferIssue.queryFailed ? "조회 오류" : "확인 안내",
              attempt!.message),
        if (error.isNotEmpty) InfoRow("조회 오류", error),
      ],
      footer: Column(mainAxisSize: MainAxisSize.min, spacing: 8, children: [
        if (!example && next.isEmpty && attempt?.original == null)
          const Text("최초 원본이 없어 상태 조회만 가능합니다"),
        if (!example && !api.writesAllowed) const Text("거래 재전송은 비활성 상태입니다"),
        if (next == "PASSWORD")
          const Text("계좌 비밀번호 확인만 남았어요. 아직 돈은 움직이지 않았어요"),
        if (next == "REVIEW")
          const Text("이상거래 확인이 끝나면 이어서 진행할 수 있어요"),
        if (next == "PASSWORD" || next == "RESUME")
          AppButton("비밀번호 입력하고 계속", onTap: checking ? null : () { requestPassword(); }),
        if (next == "PASSWORD")
          AppButton("요청 취소", kind: "line", onTap: checking ? null : () { onFinish(cancel: true); }),
        if (next == "CHECK")
          AppButton("은행 결과 확인", kind: "line", onTap: checking ? null : () { onFinish(cancel: false); }),
        if (!example && next.isEmpty)
          AppButton("동일 요청 복구",
              kind: "line",
              onTap: checking || !api.canRecover(attempt)
                  ? null
                  : () {
                      onCheck(recover: true);
                    }),
        TwoButtons(
          left: AppButton("홈으로", kind: "soft", onTap: () {
            Go.home(context);
          }),
          right: AppButton("상태 다시 확인",
              onTap: checking
                  ? null
                  : () {
                      onCheck();
                    }),
        ),
      ]),
      canBack: widget.canBack,
    );
  }
}
