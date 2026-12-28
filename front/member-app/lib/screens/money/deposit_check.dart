import "../../api/account_api.dart";
import "../../data/session.dart";
import "../../api/client.dart";
import "../../api/transfer_api.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../status/pending.dart";
import "deposit_result.dart";
import "password_check.dart";

// M24 입금 확인
class DepositCheckScreen extends StatefulWidget {
  final Account account;
  final int amount;

  final AccountApi? queries;
  final TransferApi? api;
  // 승인번호는 받지 않는다. 호출하는 곳에서 준 번호가 있을 때만 그대로 보낸다 ( 격리 시험용 ).
  final String? depositReference;
  const DepositCheckScreen( { super.key, this.queries, this.api, this.depositReference, required this.account, required this.amount } );

  @override
  State<DepositCheckScreen> createState() { return _DepositCheckScreenState(); }
}

class _DepositCheckScreenState extends State<DepositCheckScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  bool get example => !queries.useServer && isExample;
  bool get canSend => api.writesAllowed ? queries.useServer : (example && !serverReads);
  void authenticationChanged() { if (mounted) setState(() {}); }


  String error = "";
  bool confirming = false;
  bool sending = false;       // 보내는 중이면 다시 누를 수 없게

  @override
  void initState() {
    super.initState(); boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
  }

  // 입금하기 : 계좌 비밀번호 ( M24-1 ) 를 넣고 맞으면 send
  Future<void> onSend() async {
    if (sending || confirming || !sameSession || !canSend) return;
    setState(() { confirming = true; });
    final reference = api.writesAllowed ? widget.depositReference : null;
    try { await Go.to(context, PasswordCheckScreen(title: "입금", account: widget.account, onDone: (password) => send(password, reference), exampleMode: example)); }
    finally { if (mounted) setState(() { confirming = false; }); }
  }

  // 입금 요청 보내기
  Future<void> send(String accountPassword, String? reference) async {
    if (sending || !sameSession || !canSend) return;
    setState( () { sending = true; } );
    try {
      final Deal deal = await api.send( account: widget.account, type: "입금", accountPassword: accountPassword, amount: widget.amount, depositReference: reference );
      if( !mounted || !sameSession ){ return; }
      if (deal.status == '완료' && queries.useServer) await queries.readBalance(widget.account);
      if (!mounted || !sameSession) return;
      Go.only( context, depositResult( deal, api: api ) );
    } on ApiError catch (e) {
      if (mounted && sameSession) setState(() { error = e.message; });
      rethrow;
    } finally {
      if (mounted) setState(() { sending = false; });
    }
  }

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  @override
  Widget build( BuildContext context ) {
    if (!sameSession) return const Scaffold(body: Center(child: Text('같은 회원으로 다시 로그인해 주세요')));
    return AppScreen(
      header: const AppHeader( "입금" ),
      body: AppBody(
        children: [
          if (error.isNotEmpty) errorText(error),
          question( "${won( widget.amount )}을\n입금할까요?", digit: true ),
          InfoList( [
            InfoRow( "입금 계좌", "${widget.account.name} ${widget.account.no}" ),
            InfoRow( "입금 금액", won( widget.amount ) ),
            if (widget.depositReference != null) InfoRow( "승인 번호", widget.depositReference! ),
          ] ),
        ],
      ),
      footer: AppFooter(
        children: [
          TwoButtons(
            wide: true,
            left: AppButton( "취소", kind: "soft", onTap: () { Navigator.pop( context ); } ),
            right: AppButton( "입금하기", onTap: sending || confirming || !canSend ? null : onSend ),
          ),
        ],
      ),
    );
  }
}

// 결과에 맞는 화면 ( 완료 M25 , 거절 M26 , 처리중 M40 )
Widget depositResult( Deal deal, {TransferApi? api} ) {
  if( deal.status == "완료" ){ return DepositDoneScreen( deal: deal ); }
  if( deal.status == "거절" ){ return DepositFailScreen( deal: deal ); }
  return PendingScreen( deal: deal, api: api );
}
