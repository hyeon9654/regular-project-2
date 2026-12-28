import "../data/models.dart";
import "../api/account_api.dart";
import "../api/auth_api.dart";
import "../api/explain_api.dart";
import "../data/session.dart";
import "../screens/home/deal_list.dart";
import "../screens/home/frozen_home.dart";
import "../screens/home/home.dart";
import "../screens/login/pin_login.dart";
import "../screens/money/withdraw_amount.dart";
import "../screens/status/account_status.dart";
import "../screens/status/blocked.dart";
import "../screens/status/explain_progress.dart";
import "../screens/status/explain_write.dart";
import "../screens/transfer/transfer_from.dart";
import "ui.dart";

// 화면 이동을 한곳에 모은 클래스
class Go {

  // 1. 다음 화면 열기 ( 뒤로 가기로 돌아올 수 있다 )
  static Future<void> to( BuildContext context, Widget screen ) async {
    await Navigator.push( context, MaterialPageRoute<void>( builder: ( context ) { return screen; } ) );
  }

  // 2. 지금 화면을 닫고 다음 화면 열기
  static void change( BuildContext context, Widget screen ) {
    Navigator.pushReplacement( context, MaterialPageRoute<void>( builder: ( context ) { return screen; } ) );
  }

  // 3. 열린 화면을 모두 닫고 열기 ( 뒤로 가기로 돌아가면 안 될 때 )
  static void only( BuildContext context, Widget screen ) {
    Navigator.pushAndRemoveUntil(
      context,
      MaterialPageRoute<void>( builder: ( context ) { return screen; } ),
      ( route ) { return false; },
    );
  }

  // 4. 첫 화면( M1 )만 남기고 열기 ( 뒤로 가면 첫 화면 )
  static void overFirst( BuildContext context, Widget screen ) {
    Navigator.pushAndRemoveUntil(
      context,
      MaterialPageRoute<void>( builder: ( context ) { return screen; } ),
      ( route ) { return route.isFirst; },
    );
  }

  // 5. 홈 ( 동결이면 정지 안내 홈 M42 )
  static void home( BuildContext context ) {
    only( context, homeScreen() );
  }

  static Widget homeScreen() {
    if( Session.frozen ){ return const FrozenHomeScreen(); }
    return const HomeScreen();
  }

  // 6. 홈 위에 새로 열기 ( 실패한 뒤 처음부터 다시 할 때 , 뒤로 가면 홈 )
  static void restart( BuildContext context, Widget screen ) {
    // 화면을 옮기면 context 가 사라지므로 화면 관리자를 먼저 잡아 둔다
    final NavigatorState navigator = Navigator.of( context );
    home( context );
    navigator.push( MaterialPageRoute<void>( builder: ( context ) { return screen; } ) );
  }

  // 7. 거래 내역
  static void deals( BuildContext context, {Account? account} ) {
    to( context, DealListScreen(account: account) );
  }

  // 8. 출금 ( 동결이면 제한 안내 M39 )
  static void withdraw( BuildContext context, {Account? account, AccountApi? queries} ) {
    if( Session.frozen ){ to( context, const BlockedScreen() ); return; }
    to( context, WithdrawAmountScreen(account: account, queries: queries) );
  }

  // 9. 이체 ( 동결이면 제한 안내 M39 )
  static void transfer( BuildContext context, {Account? account, AccountApi? queries} ) {
    if( Session.frozen ){ to( context, const BlockedScreen() ); return; }
    to( context, TransferFromScreen(account: account, queries: queries) );
  }

  // 10. 서류 ( 소명서류를 냈으면 절차 확인 , 아니면 계좌 상태 확인 )
  static void papers( BuildContext context ) {
    if (useServerExplanations) { to(context, const ExplainWriteScreen()); return; }
    if( Session.submitted ){ to( context, const ExplainProgressScreen() ); return; }
    to( context, const AccountStatusScreen() );
  }

  // 11. 로그아웃 : 기억한 값을 지우고 , 열린 화면을 모두 닫은 뒤 첫 화면( M1 )으로 ( 뒤로 가기로 돌아올 수 없다 )
  static void logout( BuildContext context ) {
    authApi.logout();
    only( context, const PinLoginScreen() );
  }
}
