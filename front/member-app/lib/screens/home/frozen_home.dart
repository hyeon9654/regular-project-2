import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/icons.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../../data/session.dart";
import "../money/deposit_amount.dart";
import "../status/account_status.dart";
import "../status/explain_write.dart";

// M42 계좌 정지 안내 ( 계좌가 동결됐을 때의 홈 )
class FrozenHomeScreen extends StatefulWidget {
  const FrozenHomeScreen( { super.key } );

  @override
  State<FrozenHomeScreen> createState() { return _FrozenHomeScreenState(); }
}

class _FrozenHomeScreenState extends State<FrozenHomeScreen> {

  Account? account;       // 동결된 통장
  Freeze? freeze;         // 동결 정보
  String error = "";

  @override
  void initState() {
    super.initState();
    load();
  }

  // 동결된 통장과 동결 정보 불러오기
  Future<void> load() async {
    try {
      final List<Account> list = await accountApi.readAccounts();
      final Freeze info = await accountApi.readFreeze();
      if( !mounted ){ return; }
      setState( () {
        freeze = info;
        for( final Account row in list ){
          if( row.no == info.accountNo ){ account = row; }
        }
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
      header: const HomeHeader( mark: true ),
      body: AppBody.soft(
        children: [
          if( error.isNotEmpty ) errorText( error ),
          if( freeze != null ) noticeBox( freeze! ),
          if( account != null ) accountBox( account! ),
          AppButton( "계좌 상태 확인", kind: "line", onTap: () { Go.to( context, const AccountStatusScreen() ); } ),
        ],
      ),
      menu: const BottomMenu( on: "home" ),
    );
  }

  // 1. 정지 안내 상자
  Widget noticeBox( Freeze freeze ) {
    return Container(
      padding: const EdgeInsets.all( 20 ),
      decoration: BoxDecoration( color: AppColors.white, border: Border.all( color: AppColors.orangeLine, width: 1.5 ) ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 12,
        children: [
          Row(
            spacing: 8,
            children: [
              const AppIcon( "lock", size: 15, stroke: 2, color: AppColors.orange ),
              Text( "출금·이체 일시 제한", style: font( 14, weight: 600, color: AppColors.orange ) ),
            ],
          ),
          AppText( "이상거래가 감지되어 계좌 이용을 일시 제한했어요", style: font( 20, weight: 700, line: 1.45 ) ),
          subText( "고객님의 자산 보호를 위한 조치예요. 아래 기한 안에 소명서류를 제출하시면 담당 직원이 확인 후 제한 해제 여부를 알려 드려요.", color: AppColors.text ),
          // 기한
          Container(
            margin: const EdgeInsets.only( top: 4 ),
            padding: const EdgeInsets.symmetric( horizontal: 14, vertical: 12 ),
            color: const Color( 0xFFFFF7ED ),
            child: Column(
              spacing: 8,
              children: [
                noticeLine( "제한 일시", fullText( freeze.at ), 500 ),
                noticeLine( "제출 기한", "${dayText( freeze.deadline )}까지 · ${dDay( freeze.deadline, Session.now() )}", 600 ),
                noticeLine( "대상 거래", "${freeze.deals.length}건", 500 ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.only( top: 4 ),
            child: AppButton( "소명서류 제출하기", kind: "small", onTap: () { Go.to( context, const ExplainWriteScreen() ); } ),
          ),
        ],
      ),
    );
  }

  Widget noticeLine( String label, String value, int weight ) {
    return Row(
      spacing: 8,
      children: [
        Text( label, style: font( 14, color: const Color( 0xFF7C2D12 ) ) ),
        Expanded( child: Text( value, style: font( 14, weight: weight, digit: true ), textAlign: TextAlign.right ) ),
      ],
    );
  }

  // 2. 동결된 통장 상자
  Widget accountBox( Account account ) {
    return Container(
      color: AppColors.white,
      child: Stack(
        children: [
          Positioned(
            right: 12,
            top: -10,
            child: ExcludeSemantics( child: Text( "₩", style: font( 120, weight: 700, color: const Color( 0x1F9CA3AF ), line: 1 ) ) ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric( horizontal: 20, vertical: 18 ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  crossAxisAlignment: CrossAxisAlignment.baseline,
                  textBaseline: TextBaseline.alphabetic,
                  spacing: 8,
                  children: [
                    Text( account.name, style: font( 15, weight: 600 ) ),
                    Text( account.no, style: font( 13, color: AppColors.sub, digit: true ) ),
                  ],
                ),
                const SizedBox( height: 8 ),
                Text( won( account.balance ), style: font( 26, weight: 700, digit: true ) ),
                const SizedBox( height: 16 ),
                // 입금만 할 수 있다
                Row(
                  spacing: 8,
                  children: [
                    Expanded( child: depositButton() ),
                    Expanded( child: lockButton( "출금", () { Go.withdraw( context ); } ) ),
                    Expanded( child: lockButton( "이체", () { Go.transfer( context ); } ) ),
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget depositButton() {
    return Tap(
      onTap: () { Go.to( context, const DepositAmountScreen() ); },
      child: Container(
        height: 48,
        alignment: Alignment.center,
        color: AppColors.pinkLight,
        child: Text( "입금", style: font( 15, weight: 600, color: AppColors.pink ) ),
      ),
    );
  }

  // 잠긴 버튼 ( 누르면 제한 안내 M39 )
  Widget lockButton( String text, VoidCallback onTap ) {
    return Tap(
      onTap: onTap,
      child: Container(
        height: 48,
        color: AppColors.soft,
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          spacing: 4,
          children: [
            const AppIcon( "lock", size: 15, stroke: 2, color: AppColors.off ),
            Text( text, style: font( 15, color: AppColors.off ) ),
          ],
        ),
      ),
    );
  }
}
