import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../api/explain_api.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../../data/sample.dart";
import "explain_camera.dart";
import "explain_progress.dart";

// M47 재소명 접수
class ExplainAgainScreen extends StatefulWidget {
  final Explain old;       // 거부된 소명

  const ExplainAgainScreen( { super.key, required this.old } );

  @override
  State<ExplainAgainScreen> createState() { return _ExplainAgainScreenState(); }
}

class _ExplainAgainScreenState extends State<ExplainAgainScreen> {

  final ExplainForm form = ExplainForm();                          // 적은 값
  final TextEditingController text = TextEditingController();      // 추가로 설명할 내용
  Freeze? freeze;                                                  // 기한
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
    super.dispose();
  }

  // 1. 기한 불러오기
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
    if( isExample ){ setState( () { form.files.add( Sample.moreFiles[form.files.length] ); } ); }
  }

  // 3. 촬영 ( M44 에서 찍은 파일을 받아 온다 )
  Future<void> onCamera() async {
    final AttachFile? file = await openCamera( context, form.files.length + 1 );
    if( !mounted || file == null ){ return; }
    setState( () { form.files.add( file ); } );
  }

  // 4. 모두 적었는지
  bool get ready {
    return text.text.trim().isNotEmpty && form.files.isNotEmpty && form.agreed && !sending;
  }

  // 5. 재소명 접수하기
  Future<void> onSubmit() async {
    setState( () { sending = true; } );
    form.text = text.text.trim();
    try {
      await explainApi.submitAgain( widget.old.no, form );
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
      header: AppHeader( "재소명 접수", step: freeze == null ? "" : "${dayText( freeze!.deadline )}까지", due: true ),
      body: AppBody(
        padding: const EdgeInsets.fromLTRB( 20, 4, 20, 0 ),
        children: [
          // 1. 이전 소명
          InfoList(
            [
              InfoRow( "이전 접수번호", widget.old.no ),
              InfoRow( "이전 결과", widget.old.status, child: AppTag.state( widget.old.status ) ),
              InfoRow( "거부 사유", widget.old.reasonShort ),
            ],
            kind: "soft",
          ),
          // 2. 추가 설명
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 8,
            children: [
              Text( "추가로 설명할 내용", style: font( 14, weight: 600 ) ),
              AppTextArea( controller: text, minLines: 4, onChanged: () { setState( () { } ); } ),
            ],
          ),
          // 3. 추가 서류
          AttachBox(
            title: "추가 서류",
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
      footer: AppFooter( children: [ AppButton( "재소명 접수하기", onTap: ready ? onSubmit : null ) ] ),
    );
  }
}
