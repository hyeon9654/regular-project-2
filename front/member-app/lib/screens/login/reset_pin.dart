import "../../api/auth_api.dart";
import "../../common/go.dart";
import "../../common/ui.dart";
import "../signup/signup_pin.dart";
import "pin_login.dart";

// 간편비밀번호 재설정 ( M1 재설정 → M3 본인인증 뒤 , M9 와 같은 화면을 제목만 바꿔 쓴다 )
class ResetPinScreen extends StatelessWidget {
  const ResetPinScreen( { super.key } );

  @override
  Widget build( BuildContext context ) {
    return PinSetScreen(
      title: "간편비밀번호 재설정",
      step: "",
      onDone: ( context, pin ) async {
        await authApi.resetPin( pin );
        if( !context.mounted ){ return; }
        Go.only( context, const PinLoginScreen() );
      },
    );
  }
}
