import "api/client.dart";
import "common/colors.dart";
import "common/ui.dart";
import "data/session.dart";
import "screens/login/pin_login.dart";
import "screens/signup/signup_terms.dart";

// 화면 이동을 어디서든 할 수 있게 잡아 두는 열쇠 ( 로그인 시간이 지나면 client 가 첫 화면으로 보낼 때 쓴다 )
final GlobalKey<NavigatorState> appNavigator = GlobalKey<NavigatorState>();

// 앱 시작
Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();          // runApp 전에 휴대폰 저장소를 쓰려면 먼저 부른다
  await Session.loadDevice();                         // 기기 번호와 가입 표시 불러오기 ( 기기 번호가 없으면 만든다 )
  // 토큰이 15분 지나면 열린 화면을 모두 닫고 M1 로그인으로
  client.onTimeOver = () {
    appNavigator.currentState?.pushAndRemoveUntil(
      MaterialPageRoute<void>( builder: ( context ) { return const PinLoginScreen(); } ),
      ( route ) { return false; },
    );
  };
  runApp( const FinkApp() );
}

class FinkApp extends StatelessWidget {
  const FinkApp( { super.key } );

  @override
  Widget build( BuildContext context ) {
    return MaterialApp(
      title: "Fink!",
      navigatorKey: appNavigator,
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        fontFamily: "IBM Plex Sans KR",                    // pubspec.yaml 에 글꼴 파일을 넣으면 이 글꼴로 보인다
        scaffoldBackgroundColor: AppColors.white,
        textSelectionTheme: const TextSelectionThemeData( cursorColor: AppColors.pink, selectionHandleColor: AppColors.pink ),
      ),
      // 첫 화면 : 이 휴대폰으로 가입했으면 M1 간편비밀번호 로그인 , 아니면 M4 회원가입
      home: Session.joined ? const PinLoginScreen() : const SignupTermsScreen(),
    );
  }
}
