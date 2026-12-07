import "package:flutter/services.dart";
import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "open_id_photo.dart";

// M12-1 계좌 개설 3/8 정보 확인 ( 67화면 뒤에 더한 화면이라 원본 HTML 에서 번호를 밀지 않고 M12-1 로 두었다 )
class OpenInfoScreen extends StatefulWidget {
  final OpenForm form;

  const OpenInfoScreen( { super.key, required this.form } );

  @override
  State<OpenInfoScreen> createState() { return _OpenInfoScreenState(); }
}

class _OpenInfoScreenState extends State<OpenInfoScreen> {

  final TextEditingController name = TextEditingController();
  final TextEditingController phone = TextEditingController();
  String nameError = "";
  String phoneError = "";
  String error = "";         // 서버1 이 보낸 오류

  @override
  void dispose() {
    name.dispose();
    phone.dispose();
    super.dispose();
  }

  // 다음
  Future<void> onNext() async {
    // 1. 빈칸과 모양 확인 ( 휴대폰 번호는 회원가입과 같은 규칙 )
    setState( () {
      nameError = name.text.trim().isEmpty ? "이름을 입력해 주세요" : "";
      phoneError = RegExp( r"^01[016789]\d{7,8}$" ).hasMatch( phone.text ) ? "" : "휴대폰 번호를 다시 확인해 주세요";
      error = "";
    } );
    if( nameError.isNotEmpty || phoneError.isNotEmpty ){ return; }
    try {
      // 2. 로그인한 회원의 정보와 같은지 서버1 에 묻는다
      await accountApi.checkMember( name.text.trim(), phone.text );
      if( !mounted ){ return; }
      // 3. 값을 모으고 신분증 촬영으로
      widget.form.name = name.text.trim();
      widget.form.phone = phone.text;
      Go.to( context, OpenIdPhotoScreen( form: widget.form ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "3 / 8" ),
      body: AppBody(
        children: [
          question( "본인 정보를 입력해 주세요" ),
          AppField( label: "이름", controller: name, error: nameError, next: true, onChanged: () { setState( () { nameError = ""; } ); } ),
          AppField(
            label: "휴대폰 번호",
            controller: phone,
            error: phoneError,
            keyboard: TextInputType.phone,
            formatters: [ FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter( 11 ) ],
            onChanged: () { setState( () { phoneError = ""; } ); },
          ),
          noteText( "다음 단계에서 찍는 신분증의 이름과 같아야 해요" ),
          if( error.isNotEmpty ) errorText( error ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "다음", onTap: onNext ) ] ),
    );
  }
}
