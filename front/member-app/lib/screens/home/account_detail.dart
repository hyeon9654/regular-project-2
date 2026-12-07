import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../money/deposit_amount.dart";
import "../status/account_status.dart";
import "deal_detail.dart";
import "deal_list.dart";

// M20 계좌 상세
class AccountDetailScreen extends StatefulWidget {
  final Account account;

  const AccountDetailScreen( { super.key, required this.account } );

  @override
  State<AccountDetailScreen> createState() { return _AccountDetailScreenState(); }
}

class _AccountDetailScreenState extends State<AccountDetailScreen> {

  List<Deal> deals = [ ];       // 최근 거래 네 건
  String error = "";

  @override
  void initState() {
    super.initState();
    load();
  }

  // 최근 거래 불러오기
  Future<void> load() async {
    try {
      final List<Deal> recent = await accountApi.readDeals( widget.account.no, "전체", 0, 4 );
      if( !mounted ){ return; }
      setState( () {
        deals = recent;
        error = "";
      } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    final Account account = widget.account;
    return AppScreen(
      soft: true,
      header: const AppHeader( "계좌 상세" ),
      body: AppBody.soft(
        children: [
          // 1. 통장 카드
          WalletCard(
            account: account,
            at: accountApi.balanceAt(),
            onRefresh: load,
            onDeposit: () { Go.to( context, const DepositAmountScreen() ); },
            onWithdraw: () { Go.withdraw( context ); },
            onTransfer: () { Go.transfer( context ); },
          ),
          // 2. 계좌 상태
          WhiteBox(
            padding: const EdgeInsets.symmetric( horizontal: 16 ),
            child: SizedBox(
              height: 52,
              child: Row(
                spacing: 10,
                children: [
                  Expanded( child: Text( "계좌 상태", style: font( 14, color: AppColors.sub ) ) ),
                  AppTag.state( account.frozen ? "동결" : "정상" ),
                  TextTap( "상태 확인", onTap: () { Go.to( context, const AccountStatusScreen() ); }, color: AppColors.pink ),
                ],
              ),
            ),
          ),
          if( error.isNotEmpty ) errorText( error ),
          // 3. 최근 거래
          WhiteBox(
            padding: const EdgeInsets.fromLTRB( 16, 6, 16, 8 ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SizedBox(
                  height: 44,
                  child: Align( alignment: Alignment.centerLeft, child: Text( "최근 거래 내역", style: font( 16, weight: 600 ) ) ),
                ),
                for( final Deal deal in deals )
                  DealRow( deal: deal, onTap: () { openDeal( context, deal ); } ),
              ],
            ),
          ),
        ],
      ),
      footer: AppFooter(
        top: 0,
        children: [
          AppButton( "전체 거래 내역 보기", kind: "line", onTap: () { Go.to( context, DealListScreen( account: account ) ); } ),
        ],
      ),
    );
  }
}
