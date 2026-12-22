import "dart:async";
import "package:flutter/services.dart";
import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "pin_login.dart";

class DeviceEnrollmentScreen extends StatefulWidget {
  const DeviceEnrollmentScreen( { super.key } );

  @override
  State<DeviceEnrollmentScreen> createState() => _DeviceEnrollmentScreenState();
}

class _DeviceEnrollmentScreenState extends State<DeviceEnrollmentScreen> {
  final phone = TextEditingController();
  final code = TextEditingController();
  final pin = TextEditingController();
  String? challenge;
  String requestedPhone = "";
  String error = "";
  bool waiting = false;
  Timer? resendWait;

  bool get sameNumberWaiting => resendWait != null && phone.text.trim() == requestedPhone;

  @override
  void dispose() {
    resendWait?.cancel();
    phone.dispose();
    code.dispose();
    pin.dispose();
    super.dispose();
  }

  Future<void> send() async {
    if( waiting || sameNumberWaiting ){ return; }
    final number = challenge == null ? phone.text.trim() : requestedPhone;
    if( !RegExp(r"^01[016789][0-9]{7,8}$").hasMatch( number ) ){
      setState( () { error = "가입할 때 사용한 휴대폰 번호를 입력해 주세요."; } );
      return;
    }
    setState( () { waiting = true; error = ""; } );
    try {
      final id = await authApi.startDeviceEnrollment( number );
      if( !mounted ){ return; }
      resendWait?.cancel();
      resendWait = Timer( const Duration( seconds: 30 ), () {
        if( mounted ){ setState( () { resendWait = null; } ); }
      } );
      setState( () {
        requestedPhone = number;
        challenge = id;
        code.clear();
        pin.clear();
      } );
    } on ApiError catch( e ) {
      if( mounted ){ setState( () { error = e.message; } ); }
    } finally {
      if( mounted ){ setState( () { waiting = false; } ); }
    }
  }

  Future<void> complete() async {
    final id = challenge;
    if( waiting || id == null ){ return; }
    if( code.text.length != 6 || pin.text.length != 6 ){
      setState( () { error = "인증번호와 기존 간편비밀번호를 각각 6자리 입력해 주세요."; } );
      return;
    }
    final enteredPin = pin.text;
    final enteredCode = code.text;
    setState( () { waiting = true; error = ""; pin.clear(); } );
    try {
      await authApi.completeDeviceEnrollment( requestedPhone, id, enteredCode, enteredPin );
      if( !mounted ){ return; }
      Go.only( context, const PinLoginScreen( deviceEnrollmentCompleted: true ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () {
        error = e.message;
        if( e.code.startsWith("PIN_") || e.code == "DEVICE_ENROLLMENT_RESTART" ){
          challenge = null;
          code.clear();
        }
      } );
    } finally {
      if( mounted ){ setState( () { waiting = false; } ); }
    }
  }

  List<TextInputFormatter> digits( int limit ) => [
    FilteringTextInputFormatter.digitsOnly,
    LengthLimitingTextInputFormatter( limit ),
  ];

  @override
  Widget build( BuildContext context ) {
    final hasChallenge = challenge != null;
    return AppScreen(
      header: const AppHeader( "새 기기 등록" ),
      body: AppBody(
        children: [
          question( "기존 회원 본인인증" ),
          subText( "등록을 마치면 이전 기기에서는 새로 로그인할 수 없어요." ),
          if( !hasChallenge )
            AppField( label: "가입한 휴대폰 번호", controller: phone,
                keyboard: TextInputType.phone, formatters: digits( 11 ),
                onChanged: () { setState( () { error = ""; } ); } )
          else ...[
            subText( "등록된 번호라면 인증 문자가 도착해요. 인증번호는 3분 동안 사용할 수 있어요." ),
            AppField( label: "SMS 인증번호", controller: code, keyboard: TextInputType.number,
                formatters: digits( 6 ), next: true ),
            AppField( label: "기존 간편비밀번호", controller: pin, keyboard: TextInputType.number,
                formatters: digits( 6 ), secret: true ),
            TextTap( "인증번호 다시 받기", onTap: waiting || resendWait != null ? null : send ),
            TextTap( "휴대폰 번호 다시 입력", onTap: waiting ? null : () {
              setState( () { challenge = null; error = ""; code.clear(); pin.clear(); } );
            } ),
          ],
          if( !hasChallenge && sameNumberWaiting ) noteText( "인증번호는 30초 뒤에 다시 받을 수 있어요." ),
          if( error.isNotEmpty ) errorText( error ),
        ],
      ),
      footer: AppFooter( children: [
        AppButton( waiting ? "확인 중…" : hasChallenge ? "등록하기" : "인증번호 받기",
          onTap: waiting || !hasChallenge && sameNumberWaiting ? null : hasChallenge ? complete : send ),
      ] ),
    );
  }
}
