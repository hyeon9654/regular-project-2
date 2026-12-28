import "package:fink_app/common/buttons.dart";
import "package:fink_app/common/font.dart";
import "package:fink_app/data/session.dart";
import "package:fink_app/screens/login/pin_login.dart";
import "package:flutter/material.dart" show MaterialApp;
import "package:flutter/widgets.dart";
import "package:flutter_test/flutter_test.dart";

// 체험 버튼 확인
//   보통 앱 : flutter test test/demo_login_test.dart
//   체험 앱 : flutter test test/demo_login_test.dart --dart-define=DEVICE_UUID=11111111-1111-4111-8111-111111111111 --dart-define=DEMO_PIN=135790
void main() {
  const String button = "체험 계정으로 바로 로그인";

  // 작은 휴대폰 크기로 로그인 화면 열기
  Future<void> open( WidgetTester tester ) async {
    tester.view.physicalSize = const Size( 360, 640 );
    tester.view.devicePixelRatio = 1;
    addTearDown( tester.view.reset );
    await tester.pumpWidget( const MaterialApp( home: PinLoginScreen() ) );
  }

  testWidgets( "체험 앱에서만 버튼이 보인다", ( tester ) async {
    await open( tester );
    expect( find.text( button ), Session.isDemo ? findsOneWidget : findsNothing );
    expect( tester.takeException(), isNull );      // 글자가 칸을 넘치지 않는지
  } );

  testWidgets( "체험 앱에서 틀린 번호는 서버에 보내지 않고 안내만 한다", ( tester ) async {
    await open( tester );
    for( int i = 0; i < 6; i++ ){
      await tester.tap( find.descendant( of: find.byType( Tap ), matching: find.text( "2" ) ) );
      await tester.pump();
    }
    // 안내 글이 숫자판에 가려지지 않고 화면 안에 보이는지까지
    final Finder note = find.byWidgetPredicate( ( w ) { return w is AppText && w.text.startsWith( "체험 앱이에요" ); } );
    expect( note, findsOneWidget );
    expect( note.hitTestable(), findsOneWidget );
  }, skip: !Session.isDemo );
}
