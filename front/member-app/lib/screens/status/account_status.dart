import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../api/explain_api.dart";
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
import "explain_progress.dart";
import "explain_write.dart";

// M41 계좌 상태 확인
class AccountStatusScreen extends StatefulWidget {
  const AccountStatusScreen( { super.key } );

  @override
  State<AccountStatusScreen> createState() { return _AccountStatusScreenState(); }
}

class _AccountStatusScreenState extends State<AccountStatusScreen> {

  List<Account> accounts = [ ];
  Freeze? freeze;              // 동결 정보 ( 동결된 통장이 있을 때만 )
  String error = "";
  bool loading = true;

  @override
  void initState() {
    super.initState();
    load();
  }

  // 내 통장과 동결 정보 불러오기
  Future<void> load() async {
    setState(() { loading = true; error = ""; });
    try {
      final List<Account> list = await accountApi.readAccounts();
      Freeze? info;
      if (!serverReads && list.any((row) => row.frozen)) {
        info = await accountApi.readFreeze();
      }
      if( !mounted ){ return; }
      setState( () {
        accounts = list;
        freeze = info;
        loading = false;
      } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; loading = false; accounts = []; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      soft: true,
      header: const AppHeader( "계좌 상태 확인" ),
      body: AppBody.soft(
        children: [
          if (loading) const Center(child: CircularProgressIndicator()),
          if (error.isNotEmpty) errorText(error),
          if (!loading && error.isEmpty && accounts.isEmpty) const Text("조회할 수 있는 계좌가 없어요."),
          for( final Account row in accounts ) accountBox( row ),
          if (useServerExplanations) AppButton("이상거래 사건 및 소명 확인", onTap: () async {
            await Go.to(context, const ExplainWriteScreen());
            if (mounted) await load();
          }),
          if (!loading && serverReads) AppButton("계좌 상태 다시 조회", kind: "line", onTap: load),
        ],
      ),
      menu: const BottomMenu(),
    );
  }

  // 통장 하나의 상태
  Widget accountBox( Account account ) {
    final bool frozen = account.frozen;
    return WhiteBox(
      padding: const EdgeInsets.symmetric( horizontal: 20, vertical: 18 ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 12,
        children: [
          // 1. 통장 이름과 상태
          Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 2,
                  children: [
                    Text( account.name, style: font( 16, weight: 600 ) ),
                    Text( account.no, style: font( 13, color: AppColors.sub, digit: true ) ),
                  ],
                ),
              ),
              AppTag.state( account.freezeStatus ),
            ],
          ),
          // 2. 할 수 있는 거래
          Row(
            spacing: 8,
            children: [
              Expanded( child: possible( "입금", true ) ),
              Expanded( child: possible( "출금", account.freezeStatusKnown ? !frozen : null ) ),
              Expanded( child: possible( "이체", account.freezeStatusKnown ? !frozen : null ) ),
            ],
          ),
          // 3. 동결됐으면 동결 내용과 소명 버튼
          if( frozen && freeze != null ) InfoList( freezeRows( freeze! ) ),
          if( frozen && freeze != null )
            TwoButtons(
              left: AppButton( "소명 절차 확인", kind: "line", onTap: () { Go.to( context, const ExplainProgressScreen() ); } ),
              right: AppButton( "소명서류 제출", kind: "small", onTap: () { Go.to( context, const ExplainWriteScreen() ); } ),
            ),
        ],
      ),
    );
  }

  // 거래 하나의 가능 여부
  Widget possible( String text, bool? ok ) {
    return Container(
      color: AppColors.soft,
      padding: const EdgeInsets.symmetric( vertical: 10 ),
      child: Column(
        spacing: 4,
        children: [
          Text( text, style: font( 13, color: AppColors.sub ) ),
          AppTag.state( ok == null ? "미확인" : ok ? "가능" : "제한" ),
        ],
      ),
    );
  }

  // 동결 내용
  List<InfoRow> freezeRows( Freeze freeze ) {
    return [
      InfoRow( "제한 일시", fullText( freeze.at ) ),
      InfoRow( "동결번호", freeze.no ),
      InfoRow( "사건번호", freeze.caseNo ),
      InfoRow( "소명 제출 기한", "${dayText( freeze.deadline )}까지 · ${dDay( freeze.deadline, Session.now() )}" ),
    ];
  }
}
