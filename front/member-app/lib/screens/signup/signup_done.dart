import "../../common/buttons.dart";
import "../../common/go.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "../account/open_product.dart";

// M10 회원가입 7/7 가입 완료
class SignupDoneScreen extends StatelessWidget {
  final String name;

  const SignupDoneScreen( { super.key, required this.name } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "ok",
      title: "$name님, 환영해요",
      text: "회원가입이 끝났어요",
      // 홈을 열고 그 위에 계좌 개설을 연다 ( 뒤로 가면 홈 )
      footer: AppButton( "시작하기", onTap: () { Go.restart( context, const OpenProductScreen() ); } ),
    );
  }
}
