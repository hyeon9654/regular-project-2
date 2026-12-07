import "dart:async";
import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";

// M3 본인인증 ( 새 기기 등록 , 간편비밀번호 재설정 , 비밀번호 찾기에서 함께 쓴다 )
class VerifyScreen extends StatefulWidget {
  final String purpose;                                   // 쓰임
  final String sentTo;                                    // 인증번호를 보낸 곳
  final void Function( BuildContext context ) onDone;     // 인증을 마치면 할 일

  const VerifyScreen( { super.key, required this.purpose, required this.sentTo, required this.onDone } );

  @override
  State<VerifyScreen> createState() { return _VerifyScreenState(); }
}

class _VerifyScreenState extends State<VerifyScreen> {

  static const int limit = 180;                           // 인증번호는 3분

  final TextEditingController code = TextEditingController();
  Timer? timer;                                           // 1초마다 도는 시계
  int left = limit;                                       // 남은 초
  String error = "";

  // 1. 화면이 열리면 1초마다 남은 시간을 줄인다
  @override
  void initState() {
    super.initState();
    timer = Timer.periodic( const Duration( seconds: 1 ), ( timer ) {
      if( left > 0 ){ setState( () { left--; } ); }
    } );
  }

  // 2. 화면이 사라지면 시계를 멈춘다
  @override
  void dispose() {
    timer?.cancel();
    code.dispose();
    super.dispose();
  }

  // 3. 확인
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
      await authApi.checkOtp( widget.purpose, code.text );
      if( !mounted ){ return; }
      widget.onDone( context );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 4. 인증번호 다시 받기
  Future<void> onResend() async {
    try {
      await authApi.sendOtp( widget.purpose );
      if( !mounted ){ return; }
      setState( () {
        left = limit;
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
      header: const AppHeader( "본인인증" ),
      body: AppBody(
        children: [
          // 쓰임 표시
          Row(
            children: [
              Container(
                color: AppColors.soft,
                padding: const EdgeInsets.symmetric( horizontal: 10, vertical: 4 ),
                child: Text( widget.purpose, style: font( 12, weight: 600, color: AppColors.pinkDark ) ),
              ),
            ],
          ),
          question( "${widget.purpose == "비밀번호 찾기" ? "이메일로" : "문자로"} 받은 인증번호\n6자리를 입력해 주세요" ),
          subText( "${widget.sentTo}로 보냈어요" ),
          OtpInput( controller: code, onChanged: () { setState( () { error = ""; } ); } ),
          if( error.isNotEmpty ) errorText( error ),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text( "${leftText( left )} 남음", style: font( 14, weight: 600, color: AppColors.pink, digit: true ) ),
              TextTap( "인증번호 다시 받기", onTap: onResend ),
            ],
          ),
          Padding(
            padding: const EdgeInsets.only( top: 4 ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: 4,
              children: [
                noteText( "- 인증번호는 3분 동안 쓸 수 있고, 5번까지 입력할 수 있어요" ),
                noteText( "- 새 기기 등록과 잠금 해제에 이 화면을 써요" ),
                noteText( "- 비밀번호를 찾을 때는 가입한 이메일로 인증번호를 보내요" ),
              ],
            ),
          ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "확인", onTap: onCheck ) ] ),
    );
  }
}
