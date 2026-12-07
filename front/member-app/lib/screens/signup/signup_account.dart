import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "signup_phone.dart";

// M6 회원가입 3/7 아이디와 비밀번호
class SignupAccountScreen extends StatefulWidget {
  final SignupForm form;

  const SignupAccountScreen( { super.key, required this.form } );

  @override
  State<SignupAccountScreen> createState() { return _SignupAccountScreenState(); }
}

class _SignupAccountScreenState extends State<SignupAccountScreen> {

  final TextEditingController loginId = TextEditingController();
  final TextEditingController password = TextEditingController();
  final TextEditingController again = TextEditingController();
  String idError = "";
  String passwordError = "";
  String againError = "";

  @override
  void dispose() {
    loginId.dispose();
    password.dispose();
    again.dispose();
    super.dispose();
  }

  // 다음
  void onNext() {
    // 1. 아이디 모양 , 비밀번호 두 칸이 같은지 확인
    setState( () {
      idError = RegExp( r"^[A-Za-z0-9]{1,30}$" ).hasMatch( loginId.text ) ? "" : "영문과 숫자로 30자 이내로 입력해 주세요";
      passwordError = password.text.isEmpty ? "비밀번호를 입력해 주세요" : "";
      againError = password.text == again.text ? "" : "비밀번호가 서로 달라요";
    } );
    if( idError.isNotEmpty || passwordError.isNotEmpty || againError.isNotEmpty ){ return; }
    // 2. 값을 모으고 다음 화면으로
    widget.form.loginId = loginId.text;
    widget.form.password = password.text;
    Go.to( context, SignupPhoneScreen( form: widget.form ) );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "회원가입", step: "3 / 7" ),
      body: AppBody(
        children: [
          question( "아이디와 비밀번호를 정해 주세요" ),
          AppField( label: "아이디", controller: loginId, help: "영문·숫자 30자 이내", error: idError, next: true, onChanged: () { setState( () { idError = ""; } ); } ),
          AppField( label: "비밀번호", controller: password, secret: true, error: passwordError, next: true, onChanged: () { setState( () { passwordError = ""; } ); } ),
          AppField( label: "비밀번호 확인", controller: again, secret: true, error: againError, onChanged: () { setState( () { againError = ""; } ); } ),
          noteText( "새 기기 등록할 때 본인 확인에 써요" ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "다음", onTap: onNext ) ] ),
    );
  }
}
