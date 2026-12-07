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

// M16 계좌 개설 7/8 계좌 비밀번호 설정
//   출금과 이체할 때 쓰는 비밀번호 , 두 번 같게 넣으면 바로 계좌를 연다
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

  // 1. 숫자를 누를 때
  void onNumber( String number ) {
    if( pin.length == 4 ){ return; }
    setState( () {
      pin += number;
      error = "";
    } );
    if( pin.length == 4 ){ onFull(); }
  }

  // 2. 지우기
  void onDelete() {
    if( pin.isEmpty ){ return; }
    setState( () { pin = pin.substring( 0, pin.length - 1 ); } );
  }

  // 3. 네 자리를 다 눌렀을 때
  void onFull() {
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
    // 3-3. 같으면 계좌 개설
    widget.form.password = pin;
    openAccount();
  }

  // 4. 계좌 개설 : 새 계좌번호를 받으면 완료 화면 ( 뒤로 돌아올 수 없다 ) , 안 되면 처음부터 다시 입력
  Future<void> openAccount() async {
    try {
      final String no = await accountApi.openAccount( widget.form );
      if( !mounted ){ return; }
      Go.only( context, OpenDoneScreen( no: no ) );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () {
        first = "";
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
      header: const AppHeader( "계좌 개설", step: "7 / 8" ),
      body: PinArea(
        title: first.isEmpty ? "계좌 비밀번호를 정해 주세요" : "한 번 더 입력해 주세요",
        text: "숫자 4자리를 입력하세요",
        total: 4,
        count: pin.length,
        note: error.isEmpty
            ? noteText( "입력한 뒤 한 번 더 입력해 확인해요\n생년월일·같은 숫자 반복 불가", align: TextAlign.center )
            : errorText( error, align: TextAlign.center ),
      ),
      footer: Keypad( big: true, onNumber: onNumber, onDelete: onDelete ),
    );
  }
}
