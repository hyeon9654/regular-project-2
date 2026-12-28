import "dart:io";
import "package:shared_preferences/shared_preferences.dart";
import "package:fink_app/common/font.dart";
import "package:fink_app/common/ui.dart";
import "package:fink_app/data/models.dart";
import "package:fink_app/data/sample.dart";
import "package:fink_app/data/session.dart";
import "package:fink_app/screens/account/open_done.dart";
import "package:fink_app/screens/account/open_face.dart";
import "package:fink_app/screens/account/open_id_check.dart";
import "package:fink_app/screens/account/open_id_photo.dart";
import "package:fink_app/screens/account/open_password.dart";
import "package:fink_app/screens/account/open_wait.dart";
import "package:fink_app/api/account_api.dart";
import "package:fink_app/api/client.dart";
import "package:fink_app/api/member_api.dart";
import "package:fink_app/screens/me/my_info.dart";
import "package:fink_app/screens/me/my_info_edit.dart";
import "package:fink_app/screens/me/my_info_pin.dart";
import "package:fink_app/screens/account/open_product.dart";
import "package:fink_app/screens/account/open_terms.dart";
import "package:fink_app/screens/home/account_detail.dart";
import "package:fink_app/screens/home/deal_detail.dart";
import "package:fink_app/screens/home/deal_list.dart";
import "package:fink_app/screens/home/frozen_home.dart";
import "package:fink_app/screens/home/home.dart";
import "package:fink_app/screens/login/id_login.dart";
import "package:fink_app/screens/login/pin_login.dart";
import "package:fink_app/screens/login/verify.dart";
import "package:fink_app/screens/money/deposit_amount.dart";
import "package:fink_app/screens/money/deposit_check.dart";
import "package:fink_app/screens/money/deposit_result.dart";
import "package:fink_app/screens/money/password_check.dart";
import "package:fink_app/screens/money/withdraw_amount.dart";
import "package:fink_app/screens/money/withdraw_result.dart";
import "package:fink_app/screens/signup/signup_done.dart";
import "package:fink_app/screens/signup/signup_info.dart";
import "package:fink_app/screens/signup/signup_otp.dart";
import "package:fink_app/screens/signup/signup_phone.dart";
import "package:fink_app/screens/signup/signup_pin.dart";
import "package:fink_app/screens/signup/signup_terms.dart";
import "package:fink_app/screens/status/account_status.dart";
import "package:fink_app/screens/status/blocked.dart";
import "package:fink_app/screens/status/explain_again.dart";
import "package:fink_app/screens/status/explain_camera.dart";
import "package:fink_app/screens/status/explain_progress.dart";
import "package:fink_app/screens/status/explain_write.dart";
import "package:fink_app/screens/status/pending.dart";
import "package:fink_app/screens/transfer/transfer_amount.dart";
import "package:fink_app/screens/transfer/transfer_check.dart";
import "package:fink_app/screens/transfer/transfer_from.dart";
import "package:fink_app/screens/transfer/transfer_result.dart";
import "package:fink_app/screens/transfer/transfer_to.dart";
import "package:flutter/services.dart";
import "package:flutter_test/flutter_test.dart";
import "fake_bank.dart";
import "transfer_recovery_test.dart" show testCustomerToken;

// 50화면을 하나씩 열어 오류가 나거나 글자가 칸을 넘치지 않는지 확인한다 ( 실행 : flutter test )

// 1. 글꼴 넣기 ( 확인할 때는 글자가 모두 네모 칸으로 그려져 폭이 달라지므로 PC 의 맑은 고딕을 대신 쓴다 )
Future<void> loadFont() async {
  final File file = File( "C:/Windows/Fonts/malgun.ttf" );
  if( !file.existsSync() ){ return; }
  final FontLoader loader = FontLoader( "IBM Plex Sans KR" );
  loader.addFont( Future<ByteData>.value( ByteData.sublistView( file.readAsBytesSync() ) ) );
  await loader.load();
}

// 2. 화면 하나 열기 ( 360 : 작은 휴대폰 , 390 : 원본 화면 폭 ) , act 는 화면을 연 뒤 할 일
Future<void> open( WidgetTester tester, Widget Function() screen, [ Future<void> Function()? act ] ) async {
  addTearDown( tester.view.reset );
  tester.view.devicePixelRatio = 1;
  for( final double width in <double>[ 360, 390 ] ){
    // 2-1. 휴대폰 크기 정하기
    tester.view.physicalSize = Size( width, 844 );
    // 2-2. 화면을 열고 값을 불러올 때까지 기다린다
    await tester.pumpWidget( MaterialApp( theme: ThemeData( fontFamily: "IBM Plex Sans KR" ), home: screen() ) );
    await tester.pump();
    await tester.pump();
    if( act != null ){ await act(); }
    // 2-3. 오류가 없어야 한다
    expect( tester.takeException(), isNull );
    // 2-4. 다음을 위해 치운다 ( 1초마다 도는 시계도 멈춘다 )
    await tester.pumpWidget( const SizedBox() );
  }
}

// 3. 숫자판에서 숫자를 하나씩 누르기 ( 비밀번호 )
Future<void> press( WidgetTester tester, String numbers ) async {
  for( final String number in numbers.split( "" ) ){
    await tester.tap( find.text( number ) );
    await tester.pump();
  }
}

// 4. 화면에 이 글이 있는지 ( AppText 는 글자 사이에 이음 글자를 넣으므로 원래 글로 찾는다 )
Finder word( String text ) {
  return find.byWidgetPredicate( ( widget ) { return widget is AppText && widget.text == text; } );
}

void main() {

  final SignupForm form = SignupForm();
  final OpenForm openForm = OpenForm();

  setUpAll( () async {
    joinExample = true;          // 시험에서는 서버에 요청하지 않고 예시 값을 쓴다
    SharedPreferences.setMockInitialValues( { } );      // 휴대폰 저장소 대신 메모리
    await loadFont();
  } );

  // 화면마다 처음 상태에서 시작한다
  setUp( () {
    Sample.reset();
    Session.memberName = Sample.memberName;
    Session.frozen = false;
    Session.submitted = false;
    form.phone = Sample.phone;
    openForm.card = IdCard( type: "주민등록증", name: Sample.memberName, birth: Sample.birth );
  } );

  // 동결된 상태로 바꾸기
  void freeze() {
    Sample.toFrozen();
    Session.frozen = true;
  }

  // 가짜 은행에 로그인한 상태로 바꾸기 ( 실제 자료 방식의 거래 요청은 로그인한 회원만 보낼 수 있다 )
  FakeBank login() {
    Session.accessToken = testCustomerToken();
    addTearDown( Session.clear );
    return FakeBank();
  }

  // 결과 화면에 넣어 볼 거래 ( status 만 다르게 )
  Deal deal( String type, int amount, String status, { String reason = "" } ) {
    return Deal( accountNo: Sample.a1, type: type, name: type, amount: amount, after: 984500, status: status, txNo: "TX-20261126-005512", requestNo: "RQ-20261126-0102", at: DateTime( 2026, 11, 26, 12, 31 ), reason: reason );
  }

  // 로그인과 회원가입
  testWidgets( "M1 간편비밀번호 로그인", ( tester ) async { await open( tester, () { return const PinLoginScreen(); } ); } );
  testWidgets( "M2 아이디 로그인", ( tester ) async { await open( tester, () { return const IdLoginScreen(); } ); } );
  testWidgets( "M3 본인인증", ( tester ) async { await open( tester, () { return VerifyScreen( purpose: "새 기기 등록", sentTo: "010-****-5678", onDone: ( context ) { } ); } ); } );
  testWidgets( "M4 약관 동의", ( tester ) async { await open( tester, () { return const SignupTermsScreen(); } ); } );
  testWidgets( "M5 기본 정보", ( tester ) async { await open( tester, () { return SignupInfoScreen( form: form ); } ); } );
  testWidgets( "M7 휴대폰 인증", ( tester ) async { await open( tester, () { return SignupPhoneScreen( form: form ); } ); } );
  testWidgets( "M8 인증번호 입력", ( tester ) async { await open( tester, () { return SignupOtpScreen( form: form ); } ); } );
  testWidgets( "M9 간편비밀번호 설정", ( tester ) async { await open( tester, () { return SignupPinScreen( form: form ); } ); } );
  testWidgets( "M10 가입 완료", ( tester ) async { await open( tester, () { return const SignupDoneScreen( name: "홍길동" ); } ); } );

  // 계좌 개설
  testWidgets( "M11 상품 안내", ( tester ) async { await open( tester, () { return const OpenProductScreen(); } ); } );
  testWidgets( "M12 상품 약관 동의", ( tester ) async { await open( tester, () { return OpenTermsScreen( form: openForm ); } ); } );
  testWidgets( "M13 신분증 촬영", ( tester ) async { await open( tester, () { return OpenIdPhotoScreen( form: openForm ); } ); } );
  testWidgets( "M14 신분증 정보 확인 , 주민등록증", ( tester ) async {
    await open( tester, () { return OpenIdCheckScreen( form: openForm ); }, () async {
      expect( find.text( "다시 찍어 주세요" ), findsNothing );
      expect( word( "발급일자" ), findsNothing );         // 주민등록증은 발급일자를 보지 않는다
    } );
  } );
  testWidgets( "M14 신분증 정보 확인 , 운전면허증", ( tester ) async {
    openForm.card = IdCard( type: "운전면허증", name: Sample.memberName, birth: Sample.birth, issued: "2019.07.22" );
    await open( tester, () { return OpenIdCheckScreen( form: openForm ); }, () async {
      expect( find.text( "다시 찍어 주세요" ), findsNothing );
      expect( word( "2019.07.22" ), findsOneWidget );
    } );
  } );
  testWidgets( "M14 신분증 정보 확인 , 발급일자를 못 읽음", ( tester ) async {
    openForm.card = IdCard( type: "운전면허증", name: Sample.memberName, birth: Sample.birth );
    await open( tester, () { return OpenIdCheckScreen( form: openForm ); }, () async {
      expect( find.text( "다시 찍어 주세요" ), findsOneWidget );
      expect( word( "발급일자를 읽지 못했어요" ), findsOneWidget );
      expect( word( "읽지 못함" ), findsOneWidget );
    } );
  } );
  testWidgets( "M15 얼굴 촬영", ( tester ) async { await open( tester, () { return OpenFaceScreen( form: openForm ); } ); } );
  testWidgets( "M16 계좌 비밀번호 설정", ( tester ) async { await open( tester, () { return OpenPasswordScreen( form: openForm ); } ); } );
  testWidgets( "M16 계좌 비밀번호를 두 번 같게 넣고 간편비밀번호를 넣으면 M18 개설 완료", ( tester ) async {
    await open( tester, () { return OpenPasswordScreen( form: openForm ); }, () async {
      for( final String number in "25802580246810".split( "" ) ){
        await tester.tap( find.text( number ) );
        await tester.pump();
      }
      await tester.pump( const Duration( milliseconds: 500 ) );        // 화면이 넘어가는 동안 기다린다
      expect( find.byType( OpenDoneScreen ), findsOneWidget );
    } );
  } );
  testWidgets( "M18 개설 완료", ( tester ) async { await open( tester, () { return const OpenDoneScreen( no: Sample.a1 ); } ); } );
  testWidgets( "M18-1 개설 접수됨", ( tester ) async { await open( tester, () { return const OpenWaitScreen(); } ); } );

  // 내 정보
  testWidgets( "내 정보 보기", ( tester ) async {
    await open( tester, () { return const MyInfoScreen(); }, () async {
      expect( word( "010-1234-5678" ), findsOneWidget );               // 연락처는 줄표를 넣어 보여 준다
    } );
  } );
  testWidgets( "내 정보 바꾸기", ( tester ) async { await open( tester, () { return MyInfoEditScreen( info: memberApi.example ); } ); } );
  testWidgets( "내 정보 바꾸기 , 바뀐 게 없으면 다음으로 가지 않는다", ( tester ) async {
    await open( tester, () { return MyInfoEditScreen( info: memberApi.example ); }, () async {
      await tester.tap( find.text( "다음" ) );
      await tester.pump();
      expect( word( "바뀐 내용이 없어요" ), findsOneWidget );
      expect( find.byType( MyInfoPinScreen ), findsNothing );
    } );
  } );
  testWidgets( "내 정보 본인 확인 , 6자리를 넣으면 바뀐다", ( tester ) async {
    await open( tester, () { return const MyInfoPinScreen( email: "new@example.com", address: "서울 강남구 테헤란로 1" ); }, () async {
      await press( tester, "135790" );
      await tester.pump();
      expect( memberApi.example.email, "new@example.com" );
      expect( memberApi.example.address, "서울 강남구 테헤란로 1" );
    } );
  } );

  // 홈과 거래 내역
  testWidgets( "M19 홈", ( tester ) async { await open( tester, () { return const HomeScreen(); } ); } );
  testWidgets( "M19 홈에서 계좌 개설을 누르면 M11 상품 안내", ( tester ) async {
    await open( tester, () { return const HomeScreen(); }, () async {
      await tester.tap( find.text( "계좌 개설" ) );
      await tester.pump();
      await tester.pump( const Duration( milliseconds: 500 ) );        // 화면이 넘어가는 동안 기다린다
      expect( find.byType( OpenProductScreen ), findsOneWidget );
    } );
  } );
  testWidgets( "M19 홈에서 로그아웃을 누르면 M1 간편비밀번호 로그인 , 기억한 값은 지운다", ( tester ) async {
    await open( tester, () { return const HomeScreen(); }, () async {
      Session.accessToken = "example";
      await tester.tap( find.text( "로그아웃" ) );
      await tester.pump();
      await tester.pump( const Duration( milliseconds: 500 ) );        // 화면이 넘어가는 동안 기다린다
      expect( find.byType( PinLoginScreen ), findsOneWidget );
      expect( find.byType( HomeScreen ), findsNothing );               // 홈은 닫혀서 뒤로 가기로 돌아올 수 없다
      expect( Session.accessToken, "" );
      expect( Session.memberName, "" );
    } );
  } );
  testWidgets( "개설하면 홈에 새 통장이 한 줄 더 보인다", ( tester ) async {
    final FakeBank bank = login();
    joinExample = isExample;                                             // 실제 자료 방식이면 개설도 ( 가짜 ) 서버에 요청한다
    addTearDown( () { joinExample = true; } );
    final String no = ( await ( bank.queries ?? accountApi ).openAccount( openForm ) )!;
    await open( tester, () { return HomeScreen( api: bank.queries ); }, () async {
      await tester.pumpAndSettle();
      expect( find.text( no ), findsOneWidget );
    } );
  } );
  testWidgets( "M20 계좌 상세", ( tester ) async { await open( tester, () { return AccountDetailScreen( account: Sample.accounts[0] ); } ); } );
  testWidgets( "M21 거래 내역", ( tester ) async {
    freeze();
    await open( tester, () { return const DealListScreen(); } );
  } );
  testWidgets( "M22 거래 상세", ( tester ) async { await open( tester, () { return DealDetailScreen( deal: Sample.sentDeal() ); } ); } );

  // 입금과 출금
  testWidgets( "M23 입금 금액 입력", ( tester ) async { await open( tester, () { return const DepositAmountScreen(); } ); } );
  testWidgets( "M24 입금 확인", ( tester ) async { await open( tester, () { return DepositCheckScreen( account: Sample.accounts[0], amount: 100000 ); } ); } );
  testWidgets( "M24-1 입금 계좌 비밀번호", ( tester ) async {
    await open( tester, () { return PasswordCheckScreen( title: "입금", account: Sample.accounts[0], onDone: (_) async { } ); } );
  } );
  testWidgets( "M24 입금하기 다음 계좌 비밀번호를 넣으면 M25 입금 완료", ( tester ) async {
    final FakeBank bank = login();
    await open( tester, () { return DepositCheckScreen( account: Sample.accounts[0], amount: 100000, queries: bank.queries, api: bank.api ); }, () async {
      expect( find.textContaining( "승인" ), findsNothing );            // 승인번호를 묻지 않는다
      await tester.tap( find.text( "입금하기" ) );
      await tester.pump();
      await tester.pump( const Duration( milliseconds: 500 ) );        // 비밀번호 화면으로 넘어가는 동안 기다린다
      await press( tester, "2580" );
      await tester.pump( const Duration( milliseconds: 500 ) );
      expect( find.byType( DepositDoneScreen ), findsOneWidget );
    } );
  } );
  testWidgets( "M25 입금 완료", ( tester ) async { await open( tester, () { return DepositDoneScreen( deal: deal( "입금", 100000, "완료" ) ); } ); } );
  testWidgets( "M26 입금 실패", ( tester ) async { await open( tester, () { return DepositFailScreen( deal: deal( "입금", 100000, "거절" ) ); } ); } );
  testWidgets( "M27 출금 금액 입력", ( tester ) async { await open( tester, () { return const WithdrawAmountScreen(); } ); } );
  testWidgets( "M27-1 출금 계좌 비밀번호", ( tester ) async {
    await open( tester, () { return PasswordCheckScreen( title: "출금", account: Sample.accounts[0], onDone: (_) async { } ); } );
  } );
  testWidgets( "M27-1 계좌 비밀번호가 틀리면 이 화면에서 다시 입력", ( tester ) async {
    login();
    FakeBank bank = FakeBank();
    // 실제 자료 방식은 비밀번호를 따로 묻지 않고 출금 요청과 같이 보내므로 , 서버1 이 돌려준 오류 글이 보인다
    Future<void> send( String password ) async {
      if( isExample ){ return; }
      await bank.transfers.send( account: Sample.accounts[0], type: "출금", amount: 10000, accountPassword: password );
    }
    await open( tester, () {
      bank = FakeBank();                                                 // 화면 폭마다 새로 시작 ( 앞에서 틀린 요청이 남지 않게 )
      return PasswordCheckScreen( title: "출금", account: Sample.accounts[0], onDone: send );
    }, () async {
      await press( tester, "0000" );
      await tester.pumpAndSettle();
      expect( word( isExample ? "계좌 비밀번호가 맞지 않아요. 다시 입력해 주세요." : "계좌 비밀번호가 맞지 않습니다" ), findsOneWidget );
      expect( find.byType( PasswordCheckScreen ), findsOneWidget );
      expect( bank.sent, isEmpty );                                      // 틀리면 거래가 되지 않는다
    } );
  } );
  testWidgets( "M27 출금하기 다음 계좌 비밀번호를 넣으면 M28 출금 완료", ( tester ) async {
    final FakeBank bank = login();
    await open( tester, () { return WithdrawAmountScreen( queries: bank.queries, api: bank.api ); }, () async {
      await tester.pumpAndSettle();                                      // 통장 목록과 잔액을 다 받을 때까지
      await tester.tap( find.text( "+1만" ) );
      await tester.pump();
      await tester.tap( find.text( "출금하기" ) );
      await tester.pump();
      await tester.pump( const Duration( milliseconds: 500 ) );        // 비밀번호 화면으로 넘어가는 동안 기다린다
      await press( tester, "2580" );
      await tester.pump( const Duration( milliseconds: 500 ) );
      expect( find.byType( WithdrawDoneScreen ), findsOneWidget );
    } );
  } );
  testWidgets( "M28 출금 완료", ( tester ) async { await open( tester, () { return WithdrawDoneScreen( deal: deal( "출금", -100000, "완료" ) ); } ); } );
  testWidgets( "M29 출금 실패", ( tester ) async { await open( tester, () { return WithdrawFailScreen( deal: deal( "출금", -300000, "거절", reason: "잔액 부족" ), account: Sample.accounts[0] ); } ); } );

  // 이체
  testWidgets( "M30 보내는 계좌 선택", ( tester ) async { await open( tester, () { return const TransferFromScreen(); } ); } );
  testWidgets( "M31 받는 계좌번호 입력", ( tester ) async { await open( tester, () { return TransferToScreen( from: Sample.accounts[0] ); } ); } );
  testWidgets( "M32 금액 입력", ( tester ) async { await open( tester, () { return TransferAmountScreen( from: Sample.accounts[0], to: Sample.receivers[0] ); } ); } );
  testWidgets( "M33 최종 확인", ( tester ) async { await open( tester, () { return TransferCheckScreen( from: Sample.accounts[0], to: Sample.receivers[0], amount: 50000 ); } ); } );
  testWidgets( "M33-1 이체 계좌 비밀번호", ( tester ) async {
    await open( tester, () { return PasswordCheckScreen( title: "이체", account: Sample.accounts[0], onDone: (_) async { } ); } );
  } );
  testWidgets( "M33 이체하기 다음 계좌 비밀번호를 넣으면 M34 이체 완료", ( tester ) async {
    final FakeBank bank = login();
    await open( tester, () { return TransferCheckScreen( from: Sample.accounts[0], to: Sample.receivers[0], amount: 50000, queries: bank.queries, api: bank.api ); }, () async {
      await tester.tap( find.text( "이체하기" ) );
      await tester.pump();
      await tester.pump( const Duration( milliseconds: 500 ) );
      await press( tester, "2580" );
      await tester.pump( const Duration( milliseconds: 500 ) );
      expect( find.byType( TransferDoneScreen ), findsOneWidget );
    } );
  } );
  testWidgets( "M34 이체 완료", ( tester ) async { await open( tester, () { return TransferDoneScreen( deal: Sample.sentDeal() ); } ); } );
  testWidgets( "M35 이체 실패", ( tester ) async { await open( tester, () { return TransferFailScreen( deal: Sample.rejectedDeal() ); } ); } );
  testWidgets( "M36 이체 잔액 부족", ( tester ) async {
    await open( tester, () { return TransferAmountScreen( from: Sample.accounts[0], to: Sample.receivers[0] ); }, () async {
      // 9를 일곱 번 누르면 9,999,999원
      for( int i = 0; i < 7; i++ ){
        await tester.tap( find.text( "9" ) );
        await tester.pump();
      }
      expect( word( "이체 가능 잔액보다 큰 금액이에요" ), findsOneWidget );
    } );
  } );
  testWidgets( "M37 없는 계좌번호", ( tester ) async {
    final FakeBank bank = login();
    await open( tester, () { return TransferToScreen( from: Sample.accounts[0], queries: bank.queries ); }, () async {
      await tester.enterText( find.byType( TextField ), "110-999-000000" );
      await tester.pump();
      await tester.tap( find.text( "다음" ) );
      await tester.pumpAndSettle();
      expect( word( "없는 계좌번호예요. 다시 확인해 주세요." ), findsOneWidget );
    } );
  } );
  testWidgets( "M38 보내는 계좌와 같은 계좌", ( tester ) async {
    await open( tester, () { return TransferToScreen( from: Sample.accounts[0] ); }, () async {
      await tester.enterText( find.byType( TextField ), Sample.a1 );
      await tester.pump();
      await tester.tap( find.text( "다음" ) );
      await tester.pump();
      expect( word( "보내는 계좌와 같은 계좌로는 이체할 수 없어요." ), findsOneWidget );
    } );
  } );

  // 동결과 소명
  testWidgets( "M39 출금·이체 제한", ( tester ) async {
    freeze();
    await open( tester, () { return const BlockedScreen(); } );
  } );
  testWidgets( "M40 거래 처리중", ( tester ) async { await open( tester, () { return PendingScreen( deal: Sample.pendingDeal() ); } ); } );
  testWidgets( "M41 계좌 상태 확인", ( tester ) async {
    freeze();
    await open( tester, () { return const AccountStatusScreen(); } );
  } );
  testWidgets( "M42 계좌 정지 안내", ( tester ) async {
    freeze();
    await open( tester, () { return const FrozenHomeScreen(); } );
  } );
  testWidgets( "M42 계좌 정지 안내에서도 로그아웃하면 M1 , 동결 표시도 지운다", ( tester ) async {
    freeze();
    await open( tester, () { return const FrozenHomeScreen(); }, () async {
      await tester.tap( find.text( "로그아웃" ) );
      await tester.pump();
      await tester.pump( const Duration( milliseconds: 500 ) );
      expect( find.byType( PinLoginScreen ), findsOneWidget );
      expect( Session.frozen, false );
    } );
  } );
  testWidgets( "M43 소명서류 제출", ( tester ) async {
    freeze();
    await open( tester, () { return const ExplainWriteScreen(); } );
  } );
  testWidgets( "M44 소명서류 촬영", ( tester ) async { await open( tester, () { return const ExplainCameraScreen( number: 1 ); } ); } );
  testWidgets( "M45 소명 절차 확인 , M46 소명 거부 안내", ( tester ) async {
    freeze();
    Session.submitted = true;
    // 첫 번째로 열면 확인 중 , 두 번째로 열면 거부
    await open( tester, () { return const ExplainProgressScreen(); } );
  } );
  testWidgets( "M47 재소명 접수", ( tester ) async {
    freeze();
    await open( tester, () { return ExplainAgainScreen( old: Sample.refused( "EX-20261126-0031", 2 ) ); } );
  } );
}
