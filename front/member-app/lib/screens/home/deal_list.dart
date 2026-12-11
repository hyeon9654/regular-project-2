import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "deal_detail.dart";

// M21 거래 내역
class DealListScreen extends StatefulWidget {
  final AccountApi? api;
  final Account? account;       // 볼 통장 ( 없으면 첫 통장 )

  const DealListScreen( { super.key, this.account, this.api } );

  @override
  State<DealListScreen> createState() { return _DealListScreenState(); }
}

class _DealListScreenState extends State<DealListScreen> {

  static const int size = 5;                                                  // 한 번에 다섯 건
  static const List<String> types = [ "전체", "입금", "출금", "이체입금", "이체출금" ];

  Account? account;
  String type = "전체";
  int page = 0;                // 몇 번째 쪽까지 불러왔는지
  bool more = false;           // 더 있으면 true
  List<Deal> deals = [ ];
  AccountApi get api => widget.api ?? accountApi;
  bool loading = false;
  int generation = 0;
  String error = "";

  @override
  void initState() {
    super.initState();
    load();
  }

  // 1. 처음부터 불러오기 ( 화면을 열거나 거래 구분을 바꿀 때 )
  Future<void> load() async {
    final ticket = ++generation;
    setState(() { loading = true; error = ""; deals = []; more = false; });
    final filter = type;
    try {
      // 1-1. 볼 통장 정하기
      Account? target = widget.account;
      if( target == null ){
        final List<Account> list = await api.readAccounts();
        target = list.isEmpty ? null : list[0];
      }
      // 1-2. 첫 쪽 불러오기 ( 한 건 더 불러서 다음 쪽이 있는지 안다 )
      if (!mounted || ticket != generation) return;
      setState(() { account = target; });
      if (target != null) await api.readBalance(target);
      final List<Deal> first = target == null ? [ ] : await api.readDeals( target, filter, 0, size );
      final List<Deal> next = target == null ? [ ] : await api.readDeals( target, filter, 1, size );
      if( !mounted || ticket != generation ){ return; }
      setState( () {
        account = target;
        page = 0;
        deals = first;
        more = next.isNotEmpty;
        error = "";
        loading = false;
      } );
    } on ApiError catch( e ) {
      if( !mounted || ticket != generation ){ return; }
      setState( () { error = e.message; loading = false; } );
    }
  }

  // 2. 더 보기
  Future<void> onMore() async {
    if (loading || account == null) return;
    final ticket = generation;
    final filter = type;
    final nextPage = page + 1;
    final target = account!;
    setState(() { loading = true; error = ""; });
    try {
      final List<Deal> next = await api.readDeals( target, filter, nextPage, size );
      final List<Deal> last = await api.readDeals( target, filter, nextPage + 1, size );
      if( !mounted || ticket != generation ){ return; }
      setState( () {
        page = nextPage;
        loading = false;
        deals = [ ...deals, ...next ];
        more = last.isNotEmpty;
      } );
    } on ApiError catch( e ) {
      if( !mounted || ticket != generation ){ return; }
      setState( () { error = e.message; loading = false; } );
    }
  }

  // 3. 거래 구분 고르기
  void onType( String value ) {
    setState( () { type = value; } );
    load();
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "거래 내역" ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 1. 통장과 잔액
          if( account != null ) balanceBox( account! ),
          // 2. 거래 구분
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,       // 좁은 휴대폰에서는 옆으로 밀어서 본다
            padding: const EdgeInsets.fromLTRB( 20, 12, 20, 8 ),
            child: Row( spacing: 6, children: [ for( final String row in types ) typeButton( row ) ] ),
          ),
          // 3. 거래 목록
          Expanded(
            child: SingleChildScrollView(
              padding: const EdgeInsets.symmetric( horizontal: 20 ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if( loading ) const Center(child: CircularProgressIndicator()),
                  if( error.isNotEmpty ) errorText( error ),
                  if( error.isNotEmpty ) TextTap("다시 조회", onTap: load),
                  if (!loading && error.isEmpty && deals.isEmpty) const Text("거래내역이 없습니다"),
                  for( final Deal deal in deals ) dealBox( deal ),
                  if( more && !loading )
                    Tap(
                      onTap: onMore,
                      child: Container(
                        height: 48,
                        alignment: Alignment.center,
                        decoration: const BoxDecoration( border: Border( top: BorderSide( color: AppColors.line3 ) ) ),
                        child: Text( "더 보기", style: font( 14, weight: 500, color: AppColors.text ) ),
                      ),
                    ),
                ],
              ),
            ),
          ),
        ],
      ),
      menu: const BottomMenu( on: "list" ),
    );
  }

  // 통장 이름 , 잔액 , 기준 시각
  Widget balanceBox( Account account ) {
    return Container(
      padding: const EdgeInsets.fromLTRB( 20, 4, 20, 12 ),
      decoration: const BoxDecoration( border: Border( bottom: BorderSide( color: AppColors.soft, width: 8 ) ) ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 2,
        children: [
          Text( "${account.name} · ${account.no}", style: font( 14, color: AppColors.sub, digit: true ) ),
          Text( account.balanceText, style: font( 26, weight: 700, digit: true ) ),
          Text( account.readOnly ? account.copyNotice : "${timeText( api.balanceAt(account)! )} 기준", style: font( 12, color: AppColors.sub, digit: true ) ),
        ],
      ),
    );
  }

  // 거래 구분 버튼
  Widget typeButton( String text ) {
    final bool on = text == type;
    return Tap(
      onTap: () { onType( text ); },
      child: Container(
        height: 34,
        padding: const EdgeInsets.symmetric( horizontal: 12 ),
        decoration: BoxDecoration(
          color: on ? AppColors.pink : AppColors.white,
          border: Border.all( color: on ? AppColors.pink : AppColors.line ),
        ),
        child: Center(
          widthFactor: 1,
          child: Text( text, style: font( 13, weight: on ? 600 : 400, color: on ? AppColors.white : AppColors.text ) ),
        ),
      ),
    );
  }

  // 거래 한 건
  Widget dealBox( Deal deal ) {
    final TextStyle small = font( 12, color: AppColors.sub, digit: true );
    return Tap(
      onTap: () { openDeal( context, deal, api: api ); },
      child: Container(
        padding: const EdgeInsets.symmetric( vertical: 9 ),
        decoration: const BoxDecoration( border: Border( top: BorderSide( color: AppColors.line3 ) ) ),
        child: Column(
          spacing: 3,
          children: [
            // 1. 이름과 금액
            Row(
              spacing: 8,
              children: [
                Expanded( child: Text( deal.name, style: font( 15, weight: 500 ), maxLines: 1, overflow: TextOverflow.ellipsis ) ),
                Text( signed( deal.amount ), style: font( 15, weight: 600, color: deal.amount > 0 ? AppColors.pink : AppColors.ink, digit: true ) ),
              ],
            ),
            // 2. 일시와 잔액
            Row(
              spacing: 8,
              children: [
                Expanded( child: Text( "${fullText( deal.at )} · ${deal.type}", style: small, maxLines: 1, overflow: TextOverflow.ellipsis ) ),
                Text( deal.longAfter, style: small ),
              ],
            ),
            // 3. 번호와 상태
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Text( deal.showNo, style: small ),
                AppTag.state( deal.status ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
