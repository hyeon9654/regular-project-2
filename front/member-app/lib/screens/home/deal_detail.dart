import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../money/deposit_result.dart";
import "../money/withdraw_result.dart";
import "../status/pending.dart";
import "../transfer/transfer_result.dart";

// 거래를 눌렀을 때 열 화면 ( 완료 → 거래 상세 , 처리중 → M40 , 거절 → 실패 화면 )
void openDeal( BuildContext context, Deal deal, {AccountApi? api} ) {
  if (deal.accountId != null) {
    Go.to(context, DealDetailScreen(deal: deal, api: api));
    return;
  }
  if( deal.status == "처리중" ){
    Go.to( context, PendingScreen( deal: deal, canBack: true ) );
    return;
  }
  if( deal.status == "거절" ){
    if( deal.type == "입금" ){ Go.to( context, DepositFailScreen( deal: deal, canBack: true ) ); }
    else if( deal.type == "출금" ){ Go.to( context, WithdrawFailScreen( deal: deal, canBack: true ) ); }
    else { Go.to( context, TransferFailScreen( deal: deal, canBack: true ) ); }
    return;
  }
  Go.to( context, DealDetailScreen( deal: deal ) );
}

// M22 거래 상세
class DealDetailScreen extends StatefulWidget {
  final Deal deal;
  final AccountApi? api;

  const DealDetailScreen( { super.key, required this.deal, this.api } );

  @override
  State<DealDetailScreen> createState() => _DealDetailScreenState();
}

class _DealDetailScreenState extends State<DealDetailScreen> {
  late Deal deal;
  bool loading = true;
  String error = "";
  @override
  void initState() {
    super.initState();
    deal = widget.deal;
    load();
  }
  Future<void> load() async {
    setState(() { loading = true; error = ""; });
    try {
      final result = await (widget.api ?? accountApi).readDetail(widget.deal);
      if (!mounted) return;
      setState(() { deal = result; loading = false; });
    } on ApiError catch (e) {
      if (!mounted) return;
      setState(() { error = e.message; loading = false; });
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "거래 상세" ),
      body: AppBody(
        children: [
          if (loading) const Center(child: CircularProgressIndicator()),
          if (error.isNotEmpty) errorText(error),
          if (error.isNotEmpty) const Text("아래 내용은 이전 목록 조회 결과입니다"),
          if (error.isNotEmpty) TextTap("다시 조회", onTap: load),
          if (deal.accountId != null && deal.status != "완료") const Text("요청 상태입니다. 확정 원장 거래가 아니며 재전송하지 않습니다"),
          if (deal.accountId != null && deal.status == "처리중" && deal.requestNo.isNotEmpty) TextTap("상태 다시 확인", onTap: () { Go.to(context, PendingScreen(deal: deal, canBack: true)); }),
          // 1. 이름과 금액
          Padding(
            padding: const EdgeInsets.fromLTRB( 0, 8, 0, 4 ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 4,
              children: [
                Text( "${deal.type} · ${deal.name}", style: font( 15, color: AppColors.sub ) ),
                Text( signed( deal.amount ), style: font( 32, weight: 700, digit: true ) ),
              ],
            ),
          ),
          // 2. 거래 내용
          InfoList( makeRows() ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "확인", onTap: () { Navigator.pop( context ); } ) ] ),
    );
  }

  // 거래 유형마다 보여 줄 줄 만들기 ( 값이 없는 줄은 넣지 않는다 )
  List<InfoRow> makeRows() {
    final List<InfoRow> rows = [
      InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
      InfoRow( "거래 일시", fullText( deal.at ) ),
      InfoRow( "거래 유형", deal.type ),
    ];
    // 1. 계좌
    if( deal.type == "이체출금" ){
      rows.add( InfoRow( "보내는 계좌", deal.accountNo ) );
      rows.add( InfoRow( "받는 계좌", deal.otherNo ) );
    } else if( deal.type == "이체입금" ){
      rows.add( InfoRow( "보내는 계좌", deal.otherNo ) );
      rows.add( InfoRow( "받는 계좌", deal.accountNo ) );
    } else if( deal.type == "출금" ){
      rows.add( InfoRow( "출금 계좌", deal.accountNo ) );
    } else {
      rows.add( InfoRow( "입금 계좌", deal.accountNo ) );
    }
    // 2. 잔액과 번호
    rows.add( InfoRow( "거래 후 잔액", deal.afterText ) );
    if( deal.status == "완료" && deal.txNo.isNotEmpty ){ rows.add( InfoRow( "거래번호", deal.txNo ) ); }
    if( deal.requestNo.isNotEmpty ){ rows.add( InfoRow( "요청번호", deal.requestNo ) ); }
    if (deal.reason.isNotEmpty) rows.add(InfoRow("사유", deal.reason));
    return rows;
  }
}
