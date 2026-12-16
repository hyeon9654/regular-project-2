import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../../data/session.dart";
import "../signup/signup_pin.dart";

// M24-1 입금 , M27-1 출금 , M33-1 이체 계좌 비밀번호
//   통장의 비밀번호 4자리 ( 계좌 개설 7/8 에서 정한 번호 ) 를 확인하고 , 맞으면 onDone 을 한다
class PasswordCheckScreen extends StatefulWidget {
  final String title; // 머리 글 ( 입금 , 출금 , 이체 )
  final Account account; // 비밀번호를 확인할 통장 ( 입금은 받는 통장 , 출금과 이체는 돈이 나가는 통장 )
  final Future<void> Function(String accountPassword) onDone;
  final bool exampleMode;

  const PasswordCheckScreen(
      {super.key,
      required this.title,
      required this.account,
      required this.onDone,
      this.exampleMode = isExample && !serverReads});

  @override
  State<PasswordCheckScreen> createState() {
    return _PasswordCheckScreenState();
  }
}

class _PasswordCheckScreenState extends State<PasswordCheckScreen> {
  String pin = ""; // 지금 입력하는 값
  String error = ""; // 서버1 이 보낸 오류 ( 비밀번호가 틀렸을 때 )
  bool busy = false; // 확인하고 보내는 동안 true ( 더 누르지 않게 )
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  @override
  void initState() {
    super.initState();
    boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
  }

  void authenticationChanged() {
    if (mounted)
      setState(() {
        pin = '';
        error = '같은 회원으로 다시 로그인해 주세요';
      });
  }

  @override
  void dispose() {
    pin = '';
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  // 1. 숫자를 누를 때
  void onNumber(String number) {
    if (busy || !sameSession || pin.length == 4) {
      return;
    }
    setState(() {
      pin += number;
      error = "";
    });
    if (pin.length == 4) {
      onFull();
    }
  }

  // 2. 지우기
  void onDelete() {
    if (busy || pin.isEmpty) {
      return;
    }
    setState(() {
      pin = pin.substring(0, pin.length - 1);
    });
  }

  // 3. 네 자리를 다 누르면 서버1 에 맞는지 묻고 , 맞으면 입금하기 , 출금하기 , 이체하기
  Future<void> onFull() async {
    if (busy || !sameSession || pin.length != 4) return;
    final input = pin;
    setState(() {
      busy = true;
      pin = '';
    });
    try {
      // 예시만 기존 Sample 검사를 사용한다. 서버 모드에는 사전 인증 API가 없다.
      if (widget.exampleMode)
        await accountApi.checkPassword(widget.account, input);
      if (!sameSession)
        throw ApiError('SESSION_CHANGED', '같은 회원으로 다시 로그인해 주세요');
      await widget.onDone(input);
    } on ApiError catch (e) {
      // 틀리면 이 화면에서 다시 입력
      if (!mounted) {
        return;
      }
      setState(() {
        busy = false;
        pin = "";
        error = e.message;
      });
      return;
    } finally {
      if (mounted)
        setState(() {
          busy = false;
          pin = '';
        });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AppScreen(
      header: AppHeader(widget.title),
      body: PinArea(
        title: "계좌 비밀번호를 입력해 주세요",
        text: sameSession
            ? "${widget.account.name} ${widget.account.no}"
            : "같은 회원으로 다시 로그인해 주세요",
        total: 4,
        count: pin.length,
        note: error.isEmpty ? null : errorText(error, align: TextAlign.center),
      ),
      footer: Keypad(big: true, onNumber: onNumber, onDelete: onDelete),
    );
  }
}
