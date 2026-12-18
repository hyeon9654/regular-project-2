import "package:file_selector/file_selector.dart";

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
import "incident_status.dart";

// M43 소명서류 제출
class ExplainWriteScreen extends StatefulWidget {
  final ExplanationCase? incident;

  const ExplainWriteScreen( { super.key, this.incident } );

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
  bool picking = false;
  List<ExplanationCase>? cases;
  String error = "";

  @override
  void initState() {
    super.initState();
    if (useServerExplanations) {
      if (widget.incident == null) loadCases();
    } else {
      load();
    }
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

  Future<void> loadCases() async {
    try {
      final result = await explainApi.cases();
      if (!mounted) return;
      setState(() { cases = result; error = ""; });
    } on ApiError catch (e) {
      if (!mounted) return;
      setState(() { error = e.message; });
    }
  }

  Future<void> onAttach() async {
    if (picking || sending || form.files.length >= AttachBox.max) return;
    if (!useServerExplanations) {
      setState(() { form.files.add(Sample.files[form.files.length]); });
      return;
    }
    setState(() { picking = true; error = ""; });
    try {
      final file = await openFile(acceptedTypeGroups: const [
        XTypeGroup(
          label: "사진과 PDF",
          extensions: ["jpg", "jpeg", "png", "pdf"],
          mimeTypes: ["image/jpeg", "image/png", "application/pdf"],
          uniformTypeIdentifiers: ["public.jpeg", "public.png", "com.adobe.pdf"],
        ),
      ]);
      if (file == null || !mounted) return;
      final size = await file.length();
      checkAttachmentSize(size);
      final bytes = await file.readAsBytes();
      if (!mounted) return;
      checkAttachmentSize(bytes.length);
      setState(() { form.files.add(AttachFile(file.name, "${(bytes.length / 1024).ceil()}KB", bytes: bytes)); });
    } catch (e) {
      if (!mounted) return;
      setState(() { error = e is ApiError ? e.message : "파일을 열 수 없어요."; });
    } finally {
      if (mounted) setState(() { picking = false; });
    }
  }

  void checkAttachmentSize(int size) {
    final total = form.files.fold<int>(0, (sum, item) => sum + (item.bytes?.length ?? 0));
    if (size == 0 || total + size > explanationAttachmentLimit) {
      throw ApiError("FILE_TOO_BIG", "첨부 파일은 합계 5MB까지 제출할 수 있어요.");
    }
  }

  // 3. 촬영 ( M44 에서 찍은 파일을 받아 온다 )
  Future<void> onCamera() async {
    if (picking || sending || form.files.length >= AttachBox.max) return;
    setState(() { picking = true; error = ""; });
    try {
      final file = await openCamera(context, form.files.length + 1, capture: useServerExplanations);
      if (!mounted || file == null) return;
      if (useServerExplanations) checkAttachmentSize(file.bytes?.length ?? 0);
      setState(() { form.files.add(file); });
    } on ApiError catch (e) {
      if (mounted) setState(() { error = e.message; });
    } finally {
      if (mounted) setState(() { picking = false; });
    }
  }

  // 4. 모두 적었는지
  String get relation => selectedRelation == other ? otherRelation.text.trim() : selectedRelation;
  bool get canSubmit => !useServerExplanations || widget.incident?.canSubmit == true;

  bool get ready {
    return canSubmit && relation.isNotEmpty && relation.runes.length <= 30 && text.text.trim().isNotEmpty
        && form.files.isNotEmpty && form.agreed && !picking && !sending;
  }

  // 5. 제출하기
  Future<void> onSubmit() async {
    setState( () { sending = true; } );
    form.relation = relation;
    form.text = text.text.trim();
    try {
      await explainApi.submit(form, caseNo: widget.incident?.caseNo);
      if( !mounted ){ return; }
      if (useServerExplanations) {
        Navigator.of(context).pop();
      } else {
        Go.change(context, const ExplainProgressScreen());
      }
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
    if (useServerExplanations && widget.incident == null) return caseList();
    final deadline = widget.incident?.deadline ?? freeze?.deadline;
    return AppScreen(
      header: AppHeader("소명서류 제출", step: deadline == null ? "" : dDay(deadline, Session.now()), due: true),
      body: AppBody(
        padding: const EdgeInsets.fromLTRB( 20, 4, 20, 0 ),
        gap: 14,
        children: [
          // 1. 확인이 필요한 거래
          if( freeze != null ) dealList( freeze! ),
          if (widget.incident != null) Text("사건번호 ${widget.incident!.caseNo}"),
          if (!canSubmit)
            const Text("이 사건은 현재 앱에서 소명서류를 제출할 수 없어요."),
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
            onDelete: (file) { if (!sending) setState(() { form.files.remove(file); }); },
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
      footer: AppFooter(children: [AppButton("제출하기", onTap: ready ? onSubmit : null)]),
    );
  }

  Widget caseList() {
    return AppScreen(
      header: const AppHeader("이상거래 사건"),
      body: AppBody(
        padding: const EdgeInsets.all(20),
        gap: 16,
        children: [
          if (error.isNotEmpty) errorText(error),
          if (error.isNotEmpty) AppButton("다시 조회", onTap: loadCases),
          if (cases == null && error.isEmpty) const Text("소명 사건을 불러오는 중이에요."),
          if (cases?.isEmpty ?? false) const Text("조회할 수 있는 이상거래 사건이 없어요."),
          for (final item in cases ?? const <ExplanationCase>[])
            ListTile(
              title: Text(item.caseNo, style: font(15, weight: 600)),
              subtitle: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: 4,
                children: [
                  Text(item.displayStage),
                  if (item.deadline != null) Text("제출 기한 ${dayText(item.deadline!)}"),
                  if (item.explanationNo != null)
                    Text("접수번호 ${item.explanationNo} · 제출 서류 ${item.fileCount}개"),
                ],
              ),
              trailing: TextButton(
                onPressed: () => openCase(item),
                child: const Text("상세보기"),
              ),
              onTap: () => openCase(item),
            ),
        ],
      ),
    );
  }

  Future<void> openCase(ExplanationCase item) async {
    await Go.to(context, IncidentStatusScreen(caseNo: item.caseNo));
    if (mounted) await loadCases();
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
