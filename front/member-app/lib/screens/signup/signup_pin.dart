import "../../api/auth_api.dart";
import "../../api/client.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "signup_done.dart";

// M9 회원가입 6/7 간편비밀번호 설정
class SignupPinScreen extends StatelessWidget {
  final SignupForm form;

  const SignupPinScreen( { super.key, required this.form } );

  @override
  Widget build( BuildContext context ) {
    return PinSetScreen(
      title: "회원가입",
      step: "6 / 7",
      onDone: ( context, pin ) async {
        // 1. 가입 요청
        form.pin = pin;
        await authApi.signup( form );
        // 2. 이어서 로그인
        await authApi.login( pin );
        if( !context.mounted ){ return; }
        Go.only( context, SignupDoneScreen( name: form.name ) );
      },
    );
  }
}

// 간편비밀번호를 두 번 입력받는 화면 ( M9 와 간편비밀번호 재설정에서 함께 쓴다 )
class PinSetScreen extends StatefulWidget {
  final String title;
  final String step;
  final Future<void> Function( BuildContext context, String pin ) onDone;     // 두 번이 같으면 할 일

  const PinSetScreen( { super.key, required this.title, required this.step, required this.onDone } );

  @override
  State<PinSetScreen> createState() { return _PinSetScreenState(); }
}

class _PinSetScreenState extends State<PinSetScreen> {

  String first = "";       // 처음 입력한 값 ( 아직이면 빈칸 )
  String pin = "";         // 지금 입력하는 값
  String error = "";

  // 1. 숫자를 누를 때
  void onNumber( String number ) {
    if( pin.length == 6 ){ return; }
    setState( () {
      pin += number;
      error = "";
    } );
    if( pin.length == 6 ){ onFull(); }
  }

  // 2. 지우기
  void onDelete() {
    if( pin.isEmpty ){ return; }
    setState( () { pin = pin.substring( 0, pin.length - 1 ); } );
  }

  // 3. 여섯 자리를 다 눌렀을 때
  Future<void> onFull() async {
    // 3-1. 첫 번째면 기억해 두고 한 번 더
    if( first.isEmpty ){
      setState( () {
        first = pin;
        pin = "";
      } );
      return;
    }
    // 3-2. 두 번째 값이 다르면 처음부터
    if( first != pin ){
      setState( () {
        first = "";
        pin = "";
        error = "두 번 입력한 값이 달라요. 처음부터 다시 입력해 주세요.";
      } );
      return;
    }
    // 3-3. 같으면 다음 일
    try {
      await widget.onDone( context, pin );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () {
        first = "";
        pin = "";
        error = e.message;
      } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: AppHeader( widget.title, step: widget.step ),
      body: PinArea(
        title: first.isEmpty ? "간편비밀번호를 정해 주세요" : "한 번 더 입력해 주세요",
        text: "숫자 6자리를 입력하세요",
        total: 6,
        count: pin.length,
        note: error.isEmpty ? noteText( "입력한 뒤 한 번 더 입력해 확인해요", align: TextAlign.center ) : errorText( error, align: TextAlign.center ),
      ),
      footer: Keypad( big: true, onNumber: onNumber, onDelete: onDelete ),
    );
  }
}

// 비밀번호 화면의 가운데 ( 제목 , 설명 , 네모 , 안내 ) , M9 M16 M17 에서 함께 쓴다
class PinArea extends StatelessWidget {
  final String title;
  final String text;
  final int total;
  final int count;
  final Widget? note;

  const PinArea( { super.key, required this.title, required this.text, required this.total, required this.count, this.note } );

  @override
  Widget build( BuildContext context ) {
    return Center(
      child: SingleChildScrollView(
        padding: const EdgeInsets.symmetric( horizontal: 24 ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 14,
          children: [
            question( title, align: TextAlign.center ),
            subText( text, align: TextAlign.center ),
            Padding( padding: const EdgeInsets.only( top: 16 ), child: PinDots( total: total, count: count ) ),
            if( note != null ) Padding( padding: const EdgeInsets.only( top: 8 ), child: note! ),
          ],
        ),
      ),
    );
  }
}
