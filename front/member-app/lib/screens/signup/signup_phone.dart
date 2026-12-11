import "package:flutter/services.dart";
import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../login/pin_login.dart";
import "signup_otp.dart";

// M7 회원가입 3/6 휴대폰 인증
class SignupPhoneScreen extends StatefulWidget {
  final SignupForm form;

  const SignupPhoneScreen( { super.key, required this.form } );

  @override
  State<SignupPhoneScreen> createState() { return _SignupPhoneScreenState(); }
}

class _SignupPhoneScreenState extends State<SignupPhoneScreen> {

  final TextEditingController phone = TextEditingController();
  String error = "";
  bool joined = false;       // 이미 가입한 번호이면 true

  @override
  void dispose() {
    phone.dispose();
    super.dispose();
  }

  // 인증번호 받기
  Future<void> onSend() async {
    // 1. 번호 모양 확인 ( 줄표 없이 , 서버1 과 같은 규칙 )
    if( !RegExp( r"^01[016789]\d{7,8}$" ).hasMatch( phone.text ) ){
      setState( () { error = "휴대폰 번호를 다시 확인해 주세요"; } );
      return;
    }
    try {
      // 2. 서버1 에 요청하고 다음 화면으로
      await authApi.sendSignupOtp( phone.text );
      if( !mounted ){ return; }
      widget.form.phone = phone.text;
      Go.to( context, SignupOtpScreen( form: widget.form ) );
    } on ApiError catch( e ) {
      // 3. 이미 가입한 번호면 간편비밀번호 로그인으로 안내
      if( !mounted ){ return; }
      setState( () {
        error = e.message;
        joined = e.code == "ALREADY_SIGNED_UP";
      } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "회원가입", step: "3 / 6" ),
      body: AppBody(
        children: [
          question( "휴대폰 번호를 입력해 주세요" ),
          AppField(
            label: "휴대폰 번호",
            controller: phone,
            error: error,
            keyboard: TextInputType.phone,
            formatters: [ FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter( 11 ) ],
            onChanged: () { setState( () { error = ""; joined = false; } ); },
          ),
        ],
      ),
      footer: AppFooter(
        children: [
          joined
              ? AppButton( "로그인하기", onTap: () { Go.only( context, const PinLoginScreen() ); } )
              : AppButton( "인증번호 받기", onTap: onSend ),
        ],
      ),
    );
  }
}
