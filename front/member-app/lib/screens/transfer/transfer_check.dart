import "../../data/session.dart";
import "../../api/account_api.dart";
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
import "../money/password_check.dart";
import "../status/pending.dart";
import "transfer_result.dart";

// M33 이체 4/4 최종 확인
class TransferCheckScreen extends StatefulWidget {
  final Account from;       // 보내는 통장
  final Receiver to;        // 받는 사람
  final int amount;

  final AccountApi? queries;
  final TransferApi? api;
  const TransferCheckScreen( { super.key, this.queries, this.api, required this.from, required this.to, required this.amount } );

  @override
  State<TransferCheckScreen> createState() { return _TransferCheckScreenState(); }
}

class _TransferCheckScreenState extends State<TransferCheckScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  bool get example => !queries.useServer && isExample;
  bool get canSend => api.writesAllowed ? queries.useServer : (example && !serverReads);
  void authenticationChanged() { if (mounted) setState(() {}); }


  String error = "";
  bool confirming = false;
  bool sending = false;       @override
  void initState() {
    super.initState(); boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
  }

  // 보내는 중이면 다시 누를 수 없게

  // 이체하기 : 계좌 비밀번호 ( M33-1 ) 를 넣고 맞으면 send
  Future<void> onSend() async {
    if (sending || confirming || !sameSession || !canSend) return;
    setState(() { confirming = true; });
    try { await Go.to(context, PasswordCheckScreen(title: "이체", account: widget.from, onDone: send, exampleMode: example)); }
    finally { if (mounted) setState(() { confirming = false; }); }
  }

  // 이체 요청 보내기
  Future<void> send(String accountPassword) async {
    if (sending || !sameSession || !canSend) return;
    setState( () { sending = true; } );
    try {
      final Deal deal = await api.send( account: widget.from, type: "이체", accountPassword: accountPassword, amount: widget.amount, to: widget.to );
      if( !mounted || !sameSession ){ return; }
      if (deal.status == '완료' && queries.useServer) await queries.readBalance(widget.from);
      if (!mounted || !sameSession) return;
      // 결과에 맞는 화면 ( 완료 M34 , 거절 M35 , 처리중 M40 )
      if( deal.status == "완료" ){ Go.only( context, TransferDoneScreen( deal: deal ) ); }
      else if( deal.status == "거절" ){ Go.only( context, TransferFailScreen( deal: deal ) ); }
      else { Go.only( context, PendingScreen( deal: deal, api: api ) ); }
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
      header: const AppHeader( "이체", step: "4 / 4" ),
      body: AppBody(
        children: [
          if (error.isNotEmpty) errorText(error),
          question( "${widget.to.name}님에게\n${won( widget.amount )}을 보낼까요?", digit: true ),
          InfoList( [
            InfoRow( "받는 분", widget.to.name ),
            InfoRow( "받는 계좌", "Fink! ${widget.to.no}" ),
            InfoRow( "보내는 계좌", "${widget.from.name} ${widget.from.no}" ),
            InfoRow( "이체 금액", won( widget.amount ) ),
            InfoRow( "이체 후 예상 잔액", widget.from.readOnly || widget.from.balance == null ? "-" : won( widget.from.balance! - widget.amount ) ),
          ] ),
          const WarnBox( "이체한 뒤에는 취소할 수 없어요. 받는 분 이름과 계좌번호를 한 번 더 확인해 주세요." ),
        ],
      ),
      footer: AppFooter(
        children: [
          TwoButtons(
            wide: true,
            left: AppButton( "취소", kind: "soft", onTap: () { Navigator.pop( context ); } ),
            right: AppButton( "이체하기", onTap: sending || confirming || !canSend ? null : onSend ),
          ),
        ],
      ),
    );
  }
}
