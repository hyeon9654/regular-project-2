import "dart:async";
import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "signup_pin.dart";

// M8 회원가입 5/7 인증번호 입력
class SignupOtpScreen extends StatefulWidget {
  final SignupForm form;

  const SignupOtpScreen( { super.key, required this.form } );

  @override
  State<SignupOtpScreen> createState() { return _SignupOtpScreenState(); }
}

class _SignupOtpScreenState extends State<SignupOtpScreen> {

  static const int limit = 180;       // 인증번호는 3분
  static const int rest = 30;         // 다시 받기는 30초 뒤

  final TextEditingController code = TextEditingController();
  Timer? timer;
  int left = limit;                   // 남은 초
  int wait = rest;                    // 다시 받기까지 남은 초
  String error = "";

  @override
  void initState() {
    super.initState();
    // 1초마다 두 시간을 함께 줄인다
    timer = Timer.periodic( const Duration( seconds: 1 ), ( timer ) {
      setState( () {
        if( left > 0 ){ left--; }
        if( wait > 0 ){ wait--; }
      } );
    } );
  }

  @override
  void dispose() {
    timer?.cancel();
    code.dispose();
    super.dispose();
  }

  // 1. 확인
  Future<void> onCheck() async {
    if( left == 0 ){
      setState( () { error = "시간이 지났어요. 인증번호를 다시 받아 주세요."; } );
      return;
    }
    if( code.text.length != 6 ){
      setState( () { error = "인증번호 6자리를 입력해 주세요"; } );
      return;
    }
    try {
      await authApi.checkSignupOtp( widget.form.phone, code.text );
      if( !mounted ){ return; }
      Go.to( context, SignupPinScreen( form: widget.form ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 2. 다시 받기
  Future<void> onResend() async {
    try {
      await authApi.sendSignupOtp( widget.form.phone );
      if( !mounted ){ return; }
      setState( () {
        left = limit;
        wait = rest;
        code.clear();
        error = "";
      } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "회원가입", step: "5 / 7" ),
      body: AppBody(
        children: [
          question( "인증번호 6자리를 입력해 주세요" ),
          subText( "${phoneText( widget.form.phone )}로 보냈어요" ),
          OtpInput( controller: code, onChanged: () { setState( () { error = ""; } ); } ),
          if( error.isNotEmpty ) errorText( error ),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text( leftText( left ), style: font( 14, weight: 600, color: AppColors.pink, digit: true ) ),
              // 30초 동안은 누를 수 없다
              TextTap( wait > 0 ? "다시 받기 ($wait초 뒤)" : "다시 받기", onTap: wait > 0 ? null : onResend ),
            ],
          ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "확인", onTap: onCheck ) ] ),
    );
  }
}
