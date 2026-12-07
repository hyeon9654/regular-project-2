import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "signup_account.dart";

// M5 회원가입 2/7 기본 정보
class SignupInfoScreen extends StatefulWidget {
  final SignupForm form;

  const SignupInfoScreen( { super.key, required this.form } );

  @override
  State<SignupInfoScreen> createState() { return _SignupInfoScreenState(); }
}

class _SignupInfoScreenState extends State<SignupInfoScreen> {

  final TextEditingController name = TextEditingController();
  final TextEditingController birth = TextEditingController();
  final TextEditingController email = TextEditingController();
  String nameError = "";
  String birthError = "";
  String emailError = "";

  @override
  void dispose() {
    name.dispose();
    birth.dispose();
    email.dispose();
    super.dispose();
  }

  // 다음
  void onNext() {
    // 1. 빈칸과 모양 확인 ( 이메일은 적었을 때만 )
    setState( () {
      nameError = name.text.trim().isEmpty ? "이름을 입력해 주세요" : "";
      birthError = isDate( birth.text ) ? "" : "생년월일 8자리를 입력해 주세요";
      emailError = email.text.isEmpty || email.text.contains( "@" ) ? "" : "이메일을 다시 확인해 주세요";
    } );
    if( nameError.isNotEmpty || birthError.isNotEmpty || emailError.isNotEmpty ){ return; }
    // 2. 값을 모으고 다음 화면으로
    widget.form.name = name.text.trim();
    widget.form.birth = birth.text;
    widget.form.email = email.text;
    Go.to( context, SignupAccountScreen( form: widget.form ) );
  }

  // 1990.05.14 모양이고 실제로 있는 날인지 ( 2월 30일처럼 없는 날이면 달이 넘어가서 달라진다 )
  bool isDate( String text ) {
    if( text.length != 10 ){ return false; }
    final int year = int.parse( text.substring( 0, 4 ) );
    final int month = int.parse( text.substring( 5, 7 ) );
    final int day = int.parse( text.substring( 8, 10 ) );
    final DateTime date = DateTime( year, month, day );
    return date.month == month && date.day == day && date.isBefore( DateTime.now() );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "회원가입", step: "2 / 7" ),
      body: AppBody(
        children: [
          question( "기본 정보를 입력해 주세요" ),
          AppField( label: "이름", controller: name, error: nameError, next: true, onChanged: () { setState( () { nameError = ""; } ); } ),
          AppField(
            label: "생년월일",
            controller: birth,
            error: birthError,
            keyboard: TextInputType.number,
            formatters: [ BirthFormatter() ],
            next: true,
            onChanged: () { setState( () { birthError = ""; } ); },
          ),
          AppField(
            label: "이메일 (선택)",
            controller: email,
            error: emailError,
            keyboard: TextInputType.emailAddress,
            onChanged: () { setState( () { emailError = ""; } ); },
          ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "다음", onTap: onNext ) ] ),
    );
  }
}
