import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../signup/signup_terms.dart";
import "pin_login.dart";
import "verify.dart";

// M2 아이디 로그인 ( 새 기기 )
class IdLoginScreen extends StatefulWidget {
  const IdLoginScreen( { super.key } );

  @override
  State<IdLoginScreen> createState() { return _IdLoginScreenState(); }
}

class _IdLoginScreenState extends State<IdLoginScreen> {

  final TextEditingController loginId = TextEditingController();
  final TextEditingController password = TextEditingController();
  String error = "";

  // 화면이 사라지면 입력칸도 정리한다
  @override
  void dispose() {
    loginId.dispose();
    password.dispose();
    super.dispose();
  }

  // 1. 다음 : 아이디와 비밀번호가 맞으면 문자 본인인증으로
  Future<void> onNext() async {
    // 1-1. 빈칸 확인
    if( loginId.text.isEmpty || password.text.isEmpty ){
      setState( () { error = "아이디와 비밀번호를 입력해 주세요"; } );
      return;
    }
    try {
      // 1-2. 서버1 에 확인
      final String sentTo = await authApi.loginById( loginId.text, password.text );
      if( !mounted ){ return; }
      // 1-3. 본인인증을 마치면 이 기기가 등록되고 간편비밀번호 로그인으로
      Go.to( context, VerifyScreen(
        purpose: "새 기기 등록",
        sentTo: sentTo,
        onDone: ( context ) { Go.only( context, const PinLoginScreen() ); },
      ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 2. 비밀번호 찾기 : 이메일로 받은 인증번호 확인
  //    ( 새 비밀번호를 정하는 화면은 67화면에 없어서 확인하면 이 화면으로 돌아온다 )
  Future<void> onFind() async {
    try {
      final String sentTo = await authApi.sendOtp( "비밀번호 찾기" );
      if( !mounted ){ return; }
      Go.to( context, VerifyScreen(
        purpose: "비밀번호 찾기",
        sentTo: sentTo,
        onDone: ( context ) { Navigator.pop( context ); },
      ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    // 자판이 올라와 있으면 회원가입 안내를 숨겨 입력칸이 가려지지 않게 한다
    final bool typing = MediaQuery.viewInsetsOf( context ).bottom > 0;
    return AppScreen(
      header: const AppHeader( "아이디로 로그인" ),
      body: AppBody(
        children: [
          question( "새 기기에서 로그인" ),
          subText( "처음 쓰는 휴대폰이면 본인인증으로 기기를 등록해요.\n그다음부터는 간편비밀번호로 로그인해요." ),
          AppField( label: "아이디", controller: loginId, next: true, onChanged: () { setState( () { error = ""; } ); } ),
          AppField( label: "비밀번호", controller: password, secret: true, error: error, onChanged: () { setState( () { error = ""; } ); } ),
          Row(
            children: [
              Tap(
                onTap: onFind,
                child: Container(
                  height: 44,
                  alignment: Alignment.center,
                  child: Text( "비밀번호 찾기 (이메일 인증)", style: font( 14, color: AppColors.sub ) ),
                ),
              ),
            ],
          ),
        ],
      ),
      footer: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 회원가입 안내
          if( !typing ) Container(
            margin: const EdgeInsets.symmetric( horizontal: 20 ),
            padding: const EdgeInsets.symmetric( horizontal: 16, vertical: 14 ),
            color: AppColors.soft,
            child: Row(
              spacing: 8,
              children: [
                Expanded( child: Text( "아직 Fink! 회원이 아니신가요?", style: font( 14 ) ) ),
                TextTap( "회원가입", onTap: () { Go.to( context, const SignupTermsScreen() ); }, weight: 600, color: AppColors.pink ),
              ],
            ),
          ),
          AppFooter( children: [ AppButton( "다음 · 본인인증", onTap: onNext ) ] ),
        ],
      ),
    );
  }
}
