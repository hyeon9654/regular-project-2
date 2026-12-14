import "../../api/client.dart";
import "../../api/member_api.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../signup/signup_pin.dart";

// 내 정보 바꾸기 본인 확인 : 간편비밀번호 6자리를 받아 PUT /api/customer/me 를 보낸다
//   성공하면 true 를 들고 닫힌다 ( 앞 화면도 닫히고 내 정보 화면이 다시 불러온다 )
//   틀리면 남은 기회를 서버가 세고 , 5번 틀리면 잠긴다 ( PIN_LOCKED )
class MyInfoPinScreen extends StatefulWidget {
  final String email;
  final String address;

  const MyInfoPinScreen( { super.key, required this.email, required this.address } );

  @override
  State<MyInfoPinScreen> createState() { return _MyInfoPinScreenState(); }
}

class _MyInfoPinScreenState extends State<MyInfoPinScreen> {

  String pin = "";
  String error = "";
  bool sending = false;    // 서버에 보내는 중이면 숫자를 더 받지 않는다

  // 1. 숫자를 누를 때
  void onNumber( String number ) {
    if( sending || pin.length == 6 ){ return; }
    setState( () {
      pin += number;
      error = "";
    } );
    if( pin.length == 6 ){ send(); }
  }

  // 2. 지우기
  void onDelete() {
    if( sending || pin.isEmpty ){ return; }
    setState( () { pin = pin.substring( 0, pin.length - 1 ); } );
  }

  // 3. 보내기 : 성공하면 닫고 , 안 되면 서버 글을 보여 주고 처음부터 다시 입력
  Future<void> send() async {
    setState( () { sending = true; } );
    try {
      await memberApi.changeMyInfo( pin, widget.email, widget.address );
      if( !mounted ){ return; }
      ScaffoldMessenger.of( context ).showSnackBar( const SnackBar( content: Text( "내 정보를 바꿨어요" ) ) );
      Navigator.pop( context, true );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () {
        sending = false;
        pin = "";
        error = e.message;
      } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "본인 확인" ),
      body: PinArea(
        title: "간편비밀번호를 입력해 주세요",
        text: "내 정보를 바꾸려면 숫자 6자리를 입력하세요",
        total: 6,
        count: pin.length,
        note: error.isNotEmpty
            ? errorText( error, align: TextAlign.center )
            : noteText( sending ? "바꾸는 중이에요" : "로그인할 때 쓰는 번호예요", align: TextAlign.center ),
      ),
      footer: Keypad( big: true, onNumber: onNumber, onDelete: onDelete ),
    );
  }
}
