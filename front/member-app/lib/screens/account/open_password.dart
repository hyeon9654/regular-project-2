import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../signup/signup_pin.dart";
import "open_done.dart";
import "open_wait.dart";

// M16 계좌 개설 6/7 계좌 비밀번호 설정
//   출금과 이체할 때 쓰는 비밀번호를 두 번 같게 넣으면 , 본인 확인으로 간편비밀번호 6자리를 받고 계좌를 연다
class OpenPasswordScreen extends StatefulWidget {
  final OpenForm form;

  const OpenPasswordScreen( { super.key, required this.form } );

  @override
  State<OpenPasswordScreen> createState() { return _OpenPasswordScreenState(); }
}

class _OpenPasswordScreenState extends State<OpenPasswordScreen> {

  String first = "";       // 처음 입력한 값 ( 아직이면 빈칸 )
  String pin = "";         // 지금 입력하는 값
  String error = "";
  bool askPin = false;     // 계좌 비밀번호를 정한 뒤 간편비밀번호를 받는 중이면 true

  // 지금 받는 자리 수 ( 계좌 비밀번호 4 , 간편비밀번호 6 )
  int get total { return askPin ? 6 : 4; }

  // 1. 숫자를 누를 때
  void onNumber( String number ) {
    if( pin.length == total ){ return; }
    setState( () {
      pin += number;
      error = "";
    } );
    if( pin.length == total ){ onFull(); }
  }

  // 2. 지우기
  void onDelete() {
    if( pin.isEmpty ){ return; }
    setState( () { pin = pin.substring( 0, pin.length - 1 ); } );
  }

  // 3. 자리를 다 눌렀을 때
  void onFull() {
    // 3-0. 간편비밀번호까지 받았으면 계좌 개설
    if( askPin ){
      widget.form.pin = pin;
      openAccount();
      return;
    }
    // 3-1. 첫 번째 : 쓸 수 있는 번호인지 보고 기억해 둔다
    if( first.isEmpty ){
      final String problem = check( pin );
      setState( () {
        if( problem.isEmpty ){ first = pin; }
        error = problem;
        pin = "";
      } );
      return;
    }
    // 3-2. 두 번째 : 다르면 처음부터
    if( first != pin ){
      setState( () {
        first = "";
        pin = "";
        error = "두 번 입력한 값이 달라요. 처음부터 다시 입력해 주세요.";
      } );
      return;
    }
    // 3-3. 같으면 기억해 두고 간편비밀번호 받기
    setState( () {
      widget.form.password = pin;
      askPin = true;
      pin = "";
    } );
  }

  // 4. 계좌 개설 : 새 계좌번호를 받으면 완료 화면 ( 뒤로 돌아올 수 없다 ) , 접수만 됐으면 접수 화면 , 안 되면 간편비밀번호를 다시 입력
  Future<void> openAccount() async {
    try {
      final String? no = await accountApi.openAccount( widget.form );
      if( !mounted ){ return; }
      if( no == null ){                                            // 202 : 원장 서버가 늦어 접수만 됨
        Go.only( context, const OpenWaitScreen() );
        return;
      }
      Go.only( context, OpenDoneScreen( no: no ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      if( e.code == "OPEN_IN_PROGRESS" ){                          // 앞서 접수한 개설이 아직 처리 중 → 그 개설을 기다리는 화면
        Go.only( context, const OpenWaitScreen() );
        return;
      }
      if( e.code == "NO_ANSWER" ){                                 // 답을 못 받음 → 만들어졌을 수도 있으니 다시 보내지 않고 결과를 묻는 화면
        Go.only( context, const OpenWaitScreen( unsure: true ) );
        return;
      }
      setState( () {
        pin = "";
        error = e.message;
      } );
    }
  }

  // 쓸 수 없는 번호이면 이유를 돌려준다 ( 같은 숫자 반복 , 생년월일 )
  String check( String number ) {
    if( number.split( number[0] ).join().isEmpty ){ return "같은 숫자를 반복할 수 없어요"; }
    // 1990.05.14 → 1990 ( 연도 ) , 0514 ( 월일 ) , 9005 ( 연월 )
    final String birth = widget.form.card == null ? "" : widget.form.card!.birth.replaceAll( ".", "" );
    if( birth.length == 8 ){
      final List<String> bad = [ birth.substring( 0, 4 ), birth.substring( 4 ), birth.substring( 2, 6 ) ];
      if( bad.contains( number ) ){ return "생년월일은 쓸 수 없어요"; }
    }
    return "";
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "6 / 7" ),
      body: PinArea(
        title: askPin ? "간편비밀번호를 입력해 주세요" : first.isEmpty ? "계좌 비밀번호를 정해 주세요" : "한 번 더 입력해 주세요",
        text: askPin ? "본인 확인을 위해 숫자 6자리를 입력하세요" : "숫자 4자리를 입력하세요",
        total: total,
        count: pin.length,
        note: error.isNotEmpty
            ? errorText( error, align: TextAlign.center )
            : askPin
                ? noteText( "로그인할 때 쓰는 번호예요", align: TextAlign.center )
                : noteText( "입력한 뒤 한 번 더 입력해 확인해요\n생년월일·같은 숫자 반복 불가", align: TextAlign.center ),
      ),
      footer: Keypad( big: true, onNumber: onNumber, onDelete: onDelete ),
    );
  }
}
