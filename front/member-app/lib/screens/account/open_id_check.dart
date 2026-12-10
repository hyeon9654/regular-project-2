import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/id_check.dart";
import "../../data/models.dart";
import "open_face.dart";

// M14 계좌 개설 4/7 신분증 정보 확인
class OpenIdCheckScreen extends StatefulWidget {
  final OpenForm form;

  const OpenIdCheckScreen( { super.key, required this.form } );

  @override
  State<OpenIdCheckScreen> createState() { return _OpenIdCheckScreenState(); }
}

class _OpenIdCheckScreenState extends State<OpenIdCheckScreen> {

  bool busy = false;       // 서버에 묻는 동안 true ( 두 번 누르지 않게 )
  String error = "";       // 서버1 이 보낸 오류 ( 가입한 회원과 다른 사람 등 )

  // 맞아요 : 서버1 → 서버2 에 가입한 회원과 같은 사람인지 묻고 , 같으면 얼굴 촬영으로
  Future<void> onConfirm() async {
    setState( () {
      busy = true;
      error = "";
    } );
    try {
      await accountApi.confirmIdCard();
      if( !mounted ){ return; }
      setState( () { busy = false; } );
      Go.to( context, OpenFaceScreen( form: widget.form ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () {
        busy = false;
        error = e.message;
      } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    final IdCard card = widget.form.card!;                       // 촬영 화면에서 넣어 준 값
    final List<String> problems = idCheck.problems( card );      // 읽지 못한 것 ( 없으면 빈 목록 )
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "4 / 7" ),
      body: AppBody(
        children: [
          question( "신분증 정보가 맞나요?" ),
          Row(
            spacing: 6,
            children: [
              AppTag( card.type, "bl" ),
              if( problems.isNotEmpty ) const AppTag( "다시 찍어 주세요", "rd" ),
            ],
          ),
          // 이름 , 생년월일 , 운전면허증은 발급일자까지
          InfoList( [
            InfoRow( "이름", shown( card.name ) ),
            InfoRow( "생년월일", shown( card.birth ) ),
            if( card.type == "운전면허증" ) InfoRow( "발급일자", shown( card.issued ) ),
          ] ),
          for( final String problem in problems ) errorText( problem ),
          if( error.isNotEmpty ) errorText( error ),
          noteText( "주민등록번호 뒷자리는 가려서 보관해요. 사진은 따로 안전하게 보관하고, 계좌를 여는 확인에만 써요." ),
        ],
      ),
      footer: AppFooter(
        children: [
          TwoButtons(
            left: AppButton( "다시 찍기", kind: "soft", onTap: () { Navigator.pop( context ); } ),
            // 읽지 못한 칸이 있거나 묻는 중이면 누를 수 없다
            right: AppButton( "맞아요", onTap: problems.isEmpty && !busy ? onConfirm : null ),
          ),
        ],
      ),
    );
  }

  // 읽지 못한 칸은 그렇다고 보여 준다
  String shown( String text ) {
    return text.isEmpty ? "읽지 못함" : text;
  }
}
