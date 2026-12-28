import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../common/wave.dart";
import "../../data/session.dart";
import "../signup/signup_terms.dart";
import "device_enrollment.dart";
import "id_login.dart";
import "reset_pin.dart";
import "verify.dart";

// M1 간편비밀번호 로그인
class PinLoginScreen extends StatefulWidget {
  const PinLoginScreen( { super.key, this.deviceEnrollmentCompleted = false } );

  final bool deviceEnrollmentCompleted;

  @override
  State<PinLoginScreen> createState() { return _PinLoginScreenState(); }
}

class _PinLoginScreenState extends State<PinLoginScreen> {

  String pin = "";         // 지금까지 누른 숫자
  String error = "";       // 서버가 보낸 오류 글
  bool unknown = false;    // 서버가 이 기기를 모른다고 하면 true ( 회원가입 버튼을 보여 준다 )
  bool loggingIn = false;  // 응답을 기다리는 동안 같은 PIN 요청을 반복하지 않는다

  // 1. 숫자를 누르면 뒤에 붙이고 , 여섯 자리가 되면 로그인
  void onNumber( String number ) {
    if( loggingIn || pin.length == 6 ){ return; }
    setState( () {
      pin += number;
      error = "";
    } );
    if( pin.length < 6 ){ return; }
    // 체험 앱은 여러 사람이 한 계정을 같이 쓴다 : 틀린 번호를 서버에 보내면 5번 만에 모두 잠기므로 앱에서 먼저 막는다
    if( Session.isDemo && pin != Session.demoPin ){
      setState( () { pin = ""; error = "체험 앱이에요. 아래 체험 버튼을 눌러 로그인해 주세요."; } );
      return;
    }
    login();
  }

  // 1-2. 체험 버튼 : 간편비밀번호를 채우고 바로 로그인
  void onDemo() {
    if( loggingIn ){ return; }
    setState( () { pin = Session.demoPin; error = ""; } );
    login();
  }

  // 2. 지우기
  void onDelete() {
    if( loggingIn || pin.isEmpty ){ return; }
    setState( () { pin = pin.substring( 0, pin.length - 1 ); } );
  }

  // 3. 서버1 에 로그인 ( 틀렸거나 잠겼으면 서버가 보낸 글을 보여 준다 )
  Future<void> login() async {
    if( loggingIn ){ return; }
    setState( () { loggingIn = true; } );
    try {
      await authApi.login( pin );
      if( !mounted ){ return; }              // 기다리는 동안 화면이 닫혔으면 그만둔다
      Go.home( context );
    } on ApiError catch( e ) {
      // 가입 기록이 없는 기기 ( 서버 DB 를 비웠을 때 등 ) 면 가입 표시를 지우고 회원가입으로 안내
      if( e.code == "DEVICE_NOT_REGISTERED" ){ await Session.setJoined( false ); }
      if( !mounted ){ return; }
      setState( () {
        pin = "";
        unknown = e.code == "DEVICE_NOT_REGISTERED";
        error = unknown
            ? "${e.message}\n이 브라우저를 사용하려면 새 기기 등록을 눌러 주세요."
            : e.message;
      } );
    } finally {
      if( mounted ){ setState( () { loggingIn = false; } ); }
    }
  }

  // 4. 간편비밀번호 재설정 : 본인인증을 마치면 새 번호를 정한다
  Future<void> onReset() async {
    try {
      final String sentTo = await authApi.sendOtp( "간편비밀번호 재설정" );
      if( !mounted ){ return; }
      Go.to( context, VerifyScreen(
        purpose: "간편비밀번호 재설정",
        sentTo: sentTo,
        onDone: ( context ) { Go.change( context, const ResetPinScreen() ); },
      ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      body: Stack(
        children: [
          // 위 물결 무늬
          const Positioned( left: 0, right: 0, top: 0, height: 250, child: Wave( color: Color( 0x1FD6006F ) ) ),
          SingleChildScrollView(
            padding: EdgeInsets.fromLTRB( 24, Session.isDemo ? 48 : 88, 24, 0 ),      // 체험 버튼 자리만큼 위를 줄인다
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Center( child: Image.asset( "assets/images/fink-logo.png", height: 54, semanticLabel: "Fink!" ) ),
                const SizedBox( height: 26 ),
                question( "간편비밀번호를 입력해 주세요", align: TextAlign.center ),
                const SizedBox( height: 42 ),
                PinDots( total: 6, count: pin.length ),
                const SizedBox( height: 32 ),
                // 오류가 있으면 안내 대신 보여 준다
                if( loggingIn )
                  noteText( "로그인 확인 중이에요.", align: TextAlign.center )
                else if( Session.isDemo )
                  noteText( "체험 버튼을 누르면 비밀번호 없이 들어가요.", align: TextAlign.center )
                else if( error.isNotEmpty )
                  errorText( error, align: TextAlign.center )
                else if( widget.deviceEnrollmentCompleted )
                  noteText( "새 기기를 등록했어요. 기존 간편비밀번호로 로그인해 주세요.", align: TextAlign.center )
                else
                  noteText( joinExample ? "5번 틀리면 잠겨요. 잠기면 본인인증으로 풀 수 있어요." : "5번 틀리면 잠겨요.", align: TextAlign.center ),
                const SizedBox( height: 22 ),
                // Wrap : Row 와 같지만 자리가 모자라면 다음 줄로 넘어간다
                Wrap(
                  alignment: WrapAlignment.center,
                  spacing: 8,
                  children: [
                    if( unknown && !loggingIn ) link( "회원가입", () { Go.only( context, const SignupTermsScreen() ); } ),
                    if( !joinExample && !loggingIn && (unknown || !Session.joined) )
                      link( "새 기기 등록", () { Go.to( context, const DeviceEnrollmentScreen() ); } ),
                    if( joinExample ) ...[
                      link( "간편비밀번호 재설정", onReset ),
                      link( "아이디로 로그인", () { Go.to( context, const IdLoginScreen() ); } ),
                    ],
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
      footer: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 체험 앱에서만 보이는 버튼 ( 오류 글도 버튼 위에 둔다 : 작은 휴대폰에서 숫자판에 가려지지 않게 )
          if( Session.isDemo && error.isNotEmpty )
            Padding(
              padding: const EdgeInsets.symmetric( horizontal: 20 ),
              child: errorText( error, align: TextAlign.center ),
            ),
          if( Session.isDemo )
            Padding(
              padding: const EdgeInsets.fromLTRB( 20, 8, 20, 8 ),
              child: AppButton( "체험 계정으로 바로 로그인", onTap: loggingIn ? null : onDemo ),
            ),
          Keypad( big: true, onNumber: onNumber, onDelete: onDelete ),
        ],
      ),
    );
  }

  // 글자 버튼
  Widget link( String text, VoidCallback onTap ) {
    return Tap(
      onTap: onTap,
      child: Container(
        height: 44,
        padding: const EdgeInsets.symmetric( horizontal: 12 ),
        child: Center( widthFactor: 1, child: Text( text, style: font( 14, color: AppColors.sub ) ) ),
      ),
    );
  }
}
