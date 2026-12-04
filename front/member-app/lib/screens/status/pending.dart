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
import "../transfer/transfer_result.dart";

// M40 거래 처리중
class PendingScreen extends StatefulWidget {
  final Deal deal;
  final bool canBack;       // 거래 내역에서 열었으면 true

  const PendingScreen( { super.key, required this.deal, this.canBack = false } );

  @override
  State<PendingScreen> createState() { return _PendingScreenState(); }
}

class _PendingScreenState extends State<PendingScreen> {

  bool checking = false;       // 확인하는 중이면 다시 누를 수 없게

  // 상태 다시 확인 : 같은 요청번호로 서버에 묻는다 ( 거래를 다시 보내지 않는다 )
  Future<void> onCheck() async {
    setState( () { checking = true; } );
    final Deal deal = await transferApi.check( widget.deal );
    if( !mounted ){ return; }
    setState( () { checking = false; } );
    // 1. 아직 처리중이면 그대로
    if( deal.status == "처리중" ){ return; }
    // 2. 결과가 나왔으면 결과 화면으로
    Go.only( context, resultOf( deal ) );
  }

  // 거래 종류와 결과에 맞는 화면
  Widget resultOf( Deal deal ) {
    final bool done = deal.status == "완료";
    if( deal.type == "입금" ){
      return done ? DepositDoneScreen( deal: deal ) : DepositFailScreen( deal: deal );
    }
    if( deal.type == "출금" ){
      return done ? WithdrawDoneScreen( deal: deal ) : WithdrawFailScreen( deal: deal );
    }
    return done ? TransferDoneScreen( deal: deal ) : TransferFailScreen( deal: deal );
  }

  @override
  Widget build( BuildContext context ) {
    final Deal deal = widget.deal;
    // 이체출금은 화면에서 이체라고 부른다
    final String type = deal.type == "이체출금" ? "이체" : deal.type;
    return ResultScreen(
      kind: "go",
      title: "거래를 처리하고 있어요",
      text: "같은 거래를 다시 보내지 마세요",
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( "거래 유형", type ),
        InfoRow( "$type 계좌", deal.accountNo ),
        InfoRow( "$type 금액", deal.money ),
        InfoRow( "요청 일시", fullText( deal.at ) ),
        InfoRow( "요청번호", deal.requestNo ),
      ],
      footer: TwoButtons(
        left: AppButton( "홈으로", kind: "soft", onTap: () { Go.home( context ); } ),
        right: AppButton( "상태 다시 확인", onTap: checking ? null : onCheck ),
      ),
      canBack: widget.canBack,
    );
  }
}
