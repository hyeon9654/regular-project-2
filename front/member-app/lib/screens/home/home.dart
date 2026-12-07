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
import "../../data/session.dart";
import "../account/open_product.dart";
import "../money/deposit_amount.dart";
import "account_detail.dart";
import "deal_detail.dart";

// M19 홈
class HomeScreen extends StatefulWidget {
  const HomeScreen( { super.key } );

  @override
  State<HomeScreen> createState() { return _HomeScreenState(); }
}

class _HomeScreenState extends State<HomeScreen> {

  List<Account> accounts = [ ];      // 내 통장
  List<Deal> deals = [ ];            // 첫 통장의 최근 거래 네 건
  String error = "";

  // 1. 화면이 열리면 불러오기
  @override
  void initState() {
    super.initState();
    load();
  }

  // 2. 통장과 최근 거래 불러오기
  Future<void> load() async {
    try {
      final List<Account> list = await accountApi.readAccounts();
      final List<Deal> recent = list.isEmpty ? [ ] : await accountApi.readDeals( list[0].no, "전체", 0, 4 );
      if( !mounted ){ return; }
      setState( () {
        accounts = list;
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
    return AppScreen(
      soft: true,
      header: const HomeHeader(),
      body: AppBody.soft(
        children: [
          // 인사와 계좌 개설 ( 로그인한 채로 통장을 하나 더 만든다 )
          Container(
            constraints: const BoxConstraints( minHeight: 44 ),
            child: Row(
              spacing: 12,
              children: [
                Expanded( child: Text( Session.memberName.isEmpty ? "안녕하세요" : "${Session.memberName}님, 안녕하세요", style: font( 15, color: AppColors.sub ) ) ),
                TextTap( "계좌 개설", onTap: () { Go.to( context, const OpenProductScreen() ); }, weight: 600, color: AppColors.pink ),
              ],
            ),
          ),
          if( error.isNotEmpty ) errorText( error ),
          // 1. 첫 통장은 큰 카드
          if( accounts.isNotEmpty )
            Tap(
              onTap: () { Go.to( context, AccountDetailScreen( account: accounts[0] ) ); },
              child: WalletCard(
                account: accounts[0],
                at: accountApi.balanceAt(),
                onRefresh: load,
                onDeposit: () { Go.to( context, const DepositAmountScreen() ); },
                onWithdraw: () { Go.withdraw( context ); },
                onTransfer: () { Go.transfer( context ); },
              ),
            ),
          // 2. 나머지 통장은 한 줄씩
          for( final Account account in accounts.skip( 1 ) )
            Tap(
              onTap: () { Go.to( context, AccountDetailScreen( account: account ) ); },
              child: accountLine( account ),
            ),
          // 3. 최근 거래
          if( accounts.isNotEmpty )
            WhiteBox(
              padding: const EdgeInsets.fromLTRB( 16, 6, 16, 8 ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SizedBox(
                    height: 44,
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text( "최근 거래", style: font( 16, weight: 600 ) ),
                        TextTap( "전체보기", onTap: () { Go.deals( context ); }, color: AppColors.pink ),
                      ],
                    ),
                  ),
                  for( final Deal deal in deals )
                    DealRow( deal: deal, onTap: () { openDeal( context, deal ); } ),
                ],
              ),
            ),
        ],
      ),
      menu: const BottomMenu( on: "home" ),
    );
  }

  // 작은 통장 한 줄
  Widget accountLine( Account account ) {
    return WhiteBox(
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 2,
              children: [
                Text( account.name, style: font( 14, weight: 600 ) ),
                Text( account.no, style: font( 12, color: AppColors.sub, digit: true ) ),
              ],
            ),
          ),
          Text( won( account.balance ), style: font( 16, weight: 600, digit: true ) ),
        ],
      ),
    );
  }
}
