import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../api/explain_api.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../../data/sample.dart";
import "../../data/session.dart";
import "explain_camera.dart";
import "explain_progress.dart";

// M43 소명서류 제출
class ExplainWriteScreen extends StatefulWidget {
  const ExplainWriteScreen( { super.key } );

  @override
  State<ExplainWriteScreen> createState() { return _ExplainWriteScreenState(); }
}

class _ExplainWriteScreenState extends State<ExplainWriteScreen> {

  // 거래 상대와의 관계
  static const String other = "기타";
  static const List<String> relations = [ "중고거래 상대", "모르는 사람", "본인", "가족", "거래처", "지인", other ];

  final ExplainForm form = ExplainForm();                          // 적은 값
  final TextEditingController text = TextEditingController();      // 거래 경위
  final TextEditingController otherRelation = TextEditingController();
  String selectedRelation = "";
  Freeze? freeze;                                                  // 확인이 필요한 거래와 기한
  bool sending = false;
  String error = "";

  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  void dispose() {
    text.dispose();
    otherRelation.dispose();
    super.dispose();
  }

  // 1. 동결 정보 불러오기
  Future<void> load() async {
    try {
      final Freeze info = await accountApi.readFreeze();
      if( !mounted ){ return; }
      setState( () { freeze = info; } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 2. 파일 첨부 ( 파일 고르기 패키지를 붙이면 여기서 고른다 , 예시에서는 예시 파일이 하나씩 붙는다 )
  void onAttach() {
    if( isExample ){ setState( () { form.files.add( Sample.files[form.files.length] ); } ); }
  }

  // 3. 촬영 ( M44 에서 찍은 파일을 받아 온다 )
  Future<void> onCamera() async {
    final AttachFile? file = await openCamera( context, form.files.length + 1 );
    if( !mounted || file == null ){ return; }
    setState( () { form.files.add( file ); } );
  }

  // 4. 모두 적었는지
  String get relation => selectedRelation == other ? otherRelation.text.trim() : selectedRelation;

  bool get ready {
    return relation.isNotEmpty && text.text.trim().isNotEmpty && form.files.isNotEmpty && form.agreed && !sending;
  }

  // 5. 제출하기
  Future<void> onSubmit() async {
    setState( () { sending = true; } );
    form.relation = relation;
    form.text = text.text.trim();
    try {
      await explainApi.submit( form );
      if( !mounted ){ return; }
      Go.change( context, const ExplainProgressScreen() );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () {
        sending = false;
        error = e.message;
      } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: AppHeader( "소명서류 제출", step: freeze == null ? "" : dDay( freeze!.deadline, Session.now() ), due: true ),
      body: AppBody(
        padding: const EdgeInsets.fromLTRB( 20, 4, 20, 0 ),
        gap: 14,
        children: [
          // 1. 확인이 필요한 거래
          if( freeze != null ) dealList( freeze! ),
          // 2. 관계와 경위
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 6,
            children: [
              Text( "거래 상대와의 관계", style: font( 14, weight: 600 ) ),
              SelectBox( value: selectedRelation, items: relations, onChanged: ( item ) { setState( () { selectedRelation = item; } ); } ),
              if( selectedRelation == other )
                AppField(
                  label: "거래 상대와의 관계 직접 입력",
                  controller: otherRelation,
                  onChanged: () { setState( () { } ); },
                ),
              Padding(
                padding: const EdgeInsets.only( top: 4 ),
                child: Text( "거래 경위", style: font( 14, weight: 600 ) ),
              ),
              AppTextArea( controller: text, onChanged: () { setState( () { } ); } ),
            ],
          ),
          // 3. 증빙 서류
          AttachBox(
            title: "증빙 서류",
            files: form.files,
            onAttach: onAttach,
            onCamera: onCamera,
            onDelete: ( file ) { setState( () { form.files.remove( file ); } ); },
          ),
          // 4. 사실 확인
          CheckLine(
            text: "제출한 내용이 사실이며, 허위일 경우 불이익이 있을 수 있음을 확인합니다.",
            on: form.agreed,
            onTap: () { setState( () { form.agreed = !form.agreed; } ); },
          ),
          if( error.isNotEmpty ) errorText( error ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "제출하기", onTap: ready ? onSubmit : null ) ] ),
    );
  }

  // 확인이 필요한 거래 목록
  Widget dealList( Freeze freeze ) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 6,
      children: [
        Text( "확인이 필요한 거래 ${freeze.deals.length}건", style: font( 15, weight: 600 ) ),
        Container(
          color: AppColors.soft,
          padding: const EdgeInsets.symmetric( horizontal: 14, vertical: 4 ),
          child: Column( children: [ for( final Deal deal in freeze.deals ) dealLine( deal ) ] ),
        ),
      ],
    );
  }

  // 거래 하나 ( 거절된 이체는 받는 계좌번호를 보여 준다 )
  Widget dealLine( Deal deal ) {
    final bool refused = deal.status == "거절";
    final String name = refused ? deal.otherNo : deal.name;
    final String info = refused ? "${shortText( deal.at )} · 이체 시도 · 거절" : "${shortText( deal.at )} · ${deal.type}";
    return Padding(
      padding: const EdgeInsets.symmetric( vertical: 7 ),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 1,
              children: [
                Text( name, style: font( 14, weight: 500 ) ),
                Text( info, style: font( 13, color: AppColors.sub, digit: true ) ),
              ],
            ),
          ),
          Text( signed( deal.amount ), style: font( 14, weight: 600, digit: true ) ),
        ],
      ),
    );
  }
}
