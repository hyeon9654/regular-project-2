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

// M24 입금 승인 확인
class DepositCheckScreen extends StatefulWidget {
  final Account account;
  final int amount;

  const DepositCheckScreen( { super.key, required this.account, required this.amount } );

  @override
  State<DepositCheckScreen> createState() { return _DepositCheckScreenState(); }
}

class _DepositCheckScreenState extends State<DepositCheckScreen> {

  String error = "";
  bool confirming = false;
  bool sending = false;       // 보내는 중이면 다시 누를 수 없게

  // 입금하기 : 계좌 비밀번호 ( M24-1 ) 를 넣고 맞으면 send
  Future<void> onSend() async {
    if (sending || confirming || widget.account.readOnly || serverReads || !isExample) return;
    setState(() { confirming = true; });
    try { await Go.to(context, PasswordCheckScreen(title: "입금", account: widget.account, onDone: send)); }
    finally { if (mounted) setState(() { confirming = false; }); }
  }

  // 입금 요청 보내기
  Future<void> send(String accountPassword) async {
    if (sending) return;
    setState( () { sending = true; } );
    try {
      final Deal deal = await transferApi.send( account: widget.account, type: "입금", accountPassword: accountPassword, amount: widget.amount );
      if( !mounted ){ return; }
      Go.only( context, depositResult( deal ) );
    } on ApiError catch (e) {
      if (mounted) setState(() { error = e.message; sending = false; });
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "입금" ),
      body: AppBody(
        children: [
          if (error.isNotEmpty) errorText(error),
          question( "${won( widget.amount )}을\n입금할까요?", digit: true ),
          // 승인 방식과 승인 번호는 팀에서 협의 중
          InfoList( [
            InfoRow( "입금 계좌", "${widget.account.name} ${widget.account.no}" ),
            InfoRow( "입금 금액", won( widget.amount ) ),
            InfoRow( "승인 방식", "[협의 중]" ),
            InfoRow( "승인 번호", "[협의 중]" ),
          ] ),
          const WarnBox( "승인 번호 하나로는 한 번만 입금할 수 있어요." ),
        ],
      ),
      footer: AppFooter(
        children: [
          TwoButtons(
            wide: true,
            left: AppButton( "취소", kind: "soft", onTap: () { Navigator.pop( context ); } ),
            right: AppButton( "입금하기", onTap: sending || confirming || widget.account.readOnly || serverReads || !isExample ? null : onSend ),
          ),
        ],
      ),
    );
  }
}

// 결과에 맞는 화면 ( 완료 M25 , 거절 M26 , 처리중 M40 )
Widget depositResult( Deal deal ) {
  if( deal.status == "완료" ){ return DepositDoneScreen( deal: deal ); }
  if( deal.status == "거절" ){ return DepositFailScreen( deal: deal ); }
  return PendingScreen( deal: deal );
}
