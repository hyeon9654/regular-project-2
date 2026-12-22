import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../login/pin_login.dart";
import "signup_info.dart";

// M4 회원가입 1/6 약관 동의
class SignupTermsScreen extends StatefulWidget {
  const SignupTermsScreen( { super.key } );

  @override
  State<SignupTermsScreen> createState() { return _SignupTermsScreenState(); }
}

class _SignupTermsScreenState extends State<SignupTermsScreen> {

  final List<String> items = [ "(필수) 서비스 이용약관", "(필수) 전자금융거래", "(필수) 개인정보 수집", "(선택) 마케팅 수신" ];
  final List<bool> values = [ false, false, false, false ];

  // 필수 약관 세 개에 모두 동의했는지
  bool get ready { return values[0] && values[1] && values[2]; }

  // 다음 : 지금부터 적는 값을 form 하나에 모은다
  void onNext() {
    final SignupForm form = SignupForm();
    form.marketing = values[3];
    Go.to( context, SignupInfoScreen( form: form ) );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "회원가입", step: "1 / 6" ),
      body: AppBody(
        children: [
          question( "약관에 동의해 주세요" ),
          AgreeList( items: items, values: values, onChanged: () { setState( () { } ); } ),
        ],
      ),
      footer: AppFooter(
        children: [
          Center( child: TextTap( "기존 회원 로그인", onTap: () { Go.to( context, const PinLoginScreen() ); } ) ),
          AppButton( "다음", onTap: ready ? onNext : null ),
        ],
      ),
    );
  }
}
