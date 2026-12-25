import "../../api/client.dart";
import "../../api/explain_api.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "explain_again.dart";
import "explain_write.dart";

// M45 소명 절차 확인 , M46 소명 거부 안내
class ExplainProgressScreen extends StatefulWidget {
  const ExplainProgressScreen( { super.key } );

  @override
  State<ExplainProgressScreen> createState() { return _ExplainProgressScreenState(); }
}

class _ExplainProgressScreenState extends State<ExplainProgressScreen> {

  Explain? explain;       // 진행 상태
  String error = "";

  @override
  void initState() {
    super.initState();
    if (!useServerExplanations) load();
  }

  // 진행 상태 불러오기
  Future<void> load() async {
    try {
      final Explain info = await explainApi.readProgress();
      if( !mounted ){ return; }
      setState( () { explain = info; } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    if (useServerExplanations) return const ExplainWriteScreen();
    return AppScreen(
      soft: true,
      header: const AppHeader( "소명 절차 확인" ),
      body: AppBody.soft(
        children: [
          if( error.isNotEmpty ) errorText( error ),
          if( explain != null ) ...( explain!.status == "거부" ? refusedParts( explain! ) : checkingParts( explain! ) ),
        ],
      ),
      menu: const BottomMenu( on: "profile" ),
    );
  }

  // 1. 확인 중 ( M45 ) , 아직 내지 않았으면 안내 글만 다르다
  List<Widget> checkingParts( Explain explain ) {
    final bool sent = explain.status != "제출전";
    return [
      WhiteBox(
        padding: const EdgeInsets.symmetric( horizontal: 20, vertical: 18 ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 4,
          children: [
            if( sent ) Text( "소명 접수번호 ${explain.no}", style: font( 13, color: AppColors.sub, digit: true ) ),
            AppText( sent ? "담당 직원이 서류를 확인하고 있어요" : "아직 소명서류를 제출하지 않았어요", style: font( 18, weight: 700 ) ),
            Text( sent ? "결과는 앱 알림으로 알려 드려요" : "제출하면 담당 직원이 서류를 확인해요", style: font( 13, color: AppColors.sub ) ),
          ],
        ),
      ),
      stepBox( explain ),
      if( sent )
        WhiteBox(
          padding: const EdgeInsets.symmetric( horizontal: 20 ),
          child: SizedBox(
            height: 56,
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Text( "제출한 서류 ${explain.fileCount}개", style: font( 15, weight: 600 ) ),
                // 낸 내용을 보는 화면은 67화면에 없어서 글자만 둔다
                Text( "내용 보기", style: font( 14, weight: 500, color: AppColors.pink ) ),
              ],
            ),
          ),
        ),
    ];
  }

  // 2. 거부 ( M46 )
  List<Widget> refusedParts( Explain explain ) {
    return [
      Container(
        padding: const EdgeInsets.symmetric( horizontal: 20, vertical: 18 ),
        decoration: BoxDecoration( color: AppColors.white, border: Border.all( color: AppColors.redLine, width: 1.5 ) ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 8,
          children: [
            Row(
              spacing: 8,
              children: [
                Expanded( child: Text( "소명 접수번호 ${explain.no}", style: font( 13, color: AppColors.sub, digit: true ) ) ),
                AppTag.state( explain.status ),
              ],
            ),
            AppText( "소명이 받아들여지지 않아 제한을 유지해요", style: font( 18, weight: 700, line: 1.4 ) ),
            // 거부 사유
            Container(
              color: AppColors.soft,
              padding: const EdgeInsets.symmetric( horizontal: 14, vertical: 12 ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                spacing: 4,
                children: [
                  Text( "거부 사유", style: font( 14, weight: 600, line: 1.5 ) ),
                  for( final String reason in explain.reasons ) AppText( "- $reason", style: font( 14, line: 1.5 ) ),
                ],
              ),
            ),
          ],
        ),
      ),
      stepBox( explain ),
      AppButton( "재소명 접수하기", onTap: () { Go.change( context, ExplainAgainScreen( old: explain ) ); } ),
    ];
  }

  // 진행 상태 상자
  Widget stepBox( Explain explain ) {
    return WhiteBox(
      padding: const EdgeInsets.symmetric( horizontal: 20, vertical: 18 ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 12,
        children: [
          Text( "진행 상태", style: font( 15, weight: 600 ) ),
          StepList( explain.steps ),
        ],
      ),
    );
  }
}
