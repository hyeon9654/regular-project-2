import "common/colors.dart";
import "common/ui.dart";
import "screens/login/pin_login.dart";

// 앱 시작
void main() {
  runApp( const FinkApp() );
}

class FinkApp extends StatelessWidget {
  const FinkApp( { super.key } );

  @override
  Widget build( BuildContext context ) {
    return MaterialApp(
      title: "Fink!",
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        fontFamily: "IBM Plex Sans KR",                    // pubspec.yaml 에 글꼴 파일을 넣으면 이 글꼴로 보인다
        scaffoldBackgroundColor: AppColors.white,
        textSelectionTheme: const TextSelectionThemeData( cursorColor: AppColors.pink, selectionHandleColor: AppColors.pink ),
      ),
      home: const PinLoginScreen(),                        // 첫 화면 : M1 간편비밀번호 로그인
    );
  }
}
