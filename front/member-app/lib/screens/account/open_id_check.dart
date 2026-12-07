import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/id_check.dart";
import "../../data/models.dart";
import "open_face.dart";

// M14 계좌 개설 5/8 신분증 정보 확인
class OpenIdCheckScreen extends StatelessWidget {
  final OpenForm form;

  const OpenIdCheckScreen( { super.key, required this.form } );

  @override
  Widget build( BuildContext context ) {
    final IdCard card = form.card!;                                  // 촬영 화면에서 넣어 준 값
    final List<String> problems = idCheck.problems( card, form );    // 맞지 않는 것 ( 없으면 빈 목록 )
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "5 / 8" ),
      body: AppBody(
        children: [
          question( "신분증 정보가 맞나요?" ),
          // 어떤 신분증인지와 확인 결과
          Row(
            spacing: 6,
            children: [
              AppTag( card.type, "bl" ),
              problems.isEmpty ? const AppTag( "가입 정보와 일치", "gr" ) : const AppTag( "가입 정보와 다름", "rd" ),
            ],
          ),
          // 주민등록증은 이름 , 생년월일 , 주민등록번호 , 운전면허증은 발급일자까지
          InfoList( [
            InfoRow( "이름", shown( card.name ) ),
            InfoRow( "생년월일", shown( card.birth ) ),
            InfoRow( "주민등록번호", shown( card.rrn ) ),
            if( card.type == "운전면허증" ) InfoRow( "발급일자", shown( card.issued ) ),
          ] ),
          for( final String problem in problems ) errorText( problem ),
          noteText( "주민등록번호 뒷자리는 저장하지 않아요. 사진은 따로 안전하게 보관하고, 계좌를 여는 확인에만 써요." ),
        ],
      ),
      footer: AppFooter(
        children: [
          TwoButtons(
            left: AppButton( "다시 찍기", kind: "soft", onTap: () { Navigator.pop( context ); } ),
            // 하나라도 맞지 않으면 넘어갈 수 없다
            right: AppButton( "맞아요", onTap: problems.isEmpty ? () { Go.to( context, OpenFaceScreen( form: form ) ); } : null ),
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
