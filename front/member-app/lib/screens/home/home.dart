import "deal_list.dart";
import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../api/member_api.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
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
import "../credit/credit_home.dart";

// M19 홈
class HomeScreen extends StatefulWidget {
  final AccountApi? api;
  const HomeScreen( { super.key, this.api } );

  @override
  State<HomeScreen> createState() { return _HomeScreenState(); }
}

class _HomeScreenState extends State<HomeScreen> {

  List<Account> accounts = [ ];      // 내 통장
  List<Deal> deals = [ ];            // 첫 통장의 최근 거래 네 건
  AccountApi get api => widget.api ?? accountApi;
  bool loading = false;
  int generation = 0;
  String error = "";

  // 1. 화면이 열리면 불러오기
  @override
  void initState() {
    super.initState();
    Session.authenticationChanges.addListener(authChanged);
    load();
  }

  void authChanged() {
    generation++;
    if (!mounted) return;
    setState(() { accounts = []; deals = []; error = ''; loading = false; });
    if (Session.accessToken.isNotEmpty) load();
  }

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authChanged);
    generation++;
    super.dispose();
  }

  // 2. 통장과 최근 거래 불러오기
  Future<void> load() async {
    final ticket = ++generation;
    final epoch = Session.authEpoch;
    bool current() => mounted && ticket == generation && epoch == Session.authEpoch;
    setState(() { loading = true; error = ""; accounts = []; deals = []; });
    try {
      if (api.useServer) await MemberApi(connection: api.connection).readMyInfo();
      if (!current()) return;
      final List<Account> list = await api.readAccounts();
      if (!current()) return;
      await api.readBalances(list);
      if (!current()) return;
      setState(() { accounts = list; deals = []; });
      final List<Deal> recent = list.isEmpty ? [ ] : await api.readDeals( list[0], "전체", 0, 4 );
      if (!current()) return;
      setState( () {
        accounts = list;
        deals = recent;
        error = "";
        loading = false;
      } );
    } on ApiError catch( e ) {
      if (!current()) return;
      setState( () { error = e.message; loading = false; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      soft: true,
      header: const HomeHeader(),
      body: AppBody.soft(
        children: [
          WhiteBox(child: Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
            Text('Fink! 마이너스통장',style:font(19,weight:700,color:AppColors.pink)),
            const SizedBox(height:6),Text('필요할 때 꺼내 쓰고, 여유가 생기면 갚으세요.',style:font(13,color:AppColors.sub)),
            const SizedBox(height:10),AppButton('마이너스통장 보기',onTap:()async{await Go.to(context,const CreditHomeScreen());if(mounted)await load();},kind:'line'),
          ])),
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
          if( loading ) const Center(child: CircularProgressIndicator()),
          if( error.isNotEmpty ) errorText( error ),
          if( error.isNotEmpty ) TextTap("다시 조회", onTap: load),
          if (!loading && error.isEmpty && accounts.isEmpty) const Text("계좌가 없습니다"),
          if (!loading && error.isEmpty && accounts.isEmpty) const Text("계좌 개설을 눌러 통장을 만들어 주세요"),
          // 1. 첫 통장은 큰 카드
          if( accounts.isNotEmpty )
            Tap(
              onTap: () { Go.to( context, AccountDetailScreen( account: accounts[0], api: api ) ); },
              child: WalletCard(
                account: accounts[0],
                at: api.balanceAt(accounts[0]),
                onRefresh: load,
                onDeposit: () { Go.to( context, DepositAmountScreen(account: accounts[0]) ); },
                onWithdraw: () { Go.withdraw( context, account: accounts[0] ); },
                onTransfer: () { Go.transfer( context, account: accounts[0] ); },
              ),
            ),
          // 2. 나머지 통장은 한 줄씩
          for( final Account account in accounts.skip( 1 ) )
            Tap(
              onTap: () { Go.to( context, AccountDetailScreen( account: account, api: api ) ); },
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
                        TextTap( "전체보기", onTap: () { Go.to(context, DealListScreen(account: accounts[0], api: api)); }, color: AppColors.pink ),
                      ],
                    ),
                  ),
                  if (!loading && error.isEmpty && deals.isEmpty) const Text("거래내역이 없습니다"),
                  for( final Deal deal in deals )
                    DealRow( deal: deal, onTap: () { openDeal( context, deal, api: api ); } ),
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
          Text( account.balanceText, style: font( 16, weight: 600, digit: true ) ),
        ],
      ),
    );
  }
}
