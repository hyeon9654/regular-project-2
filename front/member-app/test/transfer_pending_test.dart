import 'dart:async';
import 'package:flutter_test/flutter_test.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/common/buttons.dart';
import 'package:fink_app/common/ui.dart';
import 'package:fink_app/data/sample.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/status/pending.dart';
import 'package:fink_app/screens/money/deposit_check.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'package:fink_app/screens/money/withdraw_result.dart';
import 'package:http/http.dart' as http;
import 'transfer_recovery_test.dart'
    show
        testCustomerToken,
        transferJson,
        readReceipt,
        receiptJson,
        isolatedApi,
        withdrawal,
        pendingDeal,
        RefreshQueries;
import 'widget_test.dart' show loadFont, word;

Future<void> openPending(WidgetTester tester, Widget screen) async {
  tester.view.devicePixelRatio = 1;
  tester.view.physicalSize = const Size(360, 844);
  addTearDown(tester.view.reset);
  await tester.pumpWidget(MaterialApp(
      theme: ThemeData(fontFamily: 'IBM Plex Sans KR'), home: screen));
  await tester.pumpAndSettle();
}

void main() {
  setUpAll(loadFont);
  setUp(() {
    Session.accessToken = testCustomerToken();
    Sample.reset();
  });

  testWidgets(
      'M40 GET double click is one read, query error remains visible and never rejected',
      (tester) async {
    final gate = Completer<http.Response>();
    var gets = 0;
    final methods = <String>[];
    final api = isolatedApi((r) {
      gets++;
      methods.add(r.method);
      return gate.future;
    });
    final original = await withdrawal(api);
    await openPending(
        tester, PendingScreen(deal: pendingDeal(original), api: api));
    final dynamic state = tester.state(find.byType(PendingScreen));
    final Future<void> first = state.onCheck();
    await state.onCheck();
    await tester.pumpAndSettle();
    expect(state.canView, isTrue);
    expect(state.error, isEmpty);
    expect(state.checking, isTrue);
    expect(methods, ['GET']);
    expect(gets, 1);
    gate.complete(transferJson(
        {'code': 'HISTORY_UNAVAILABLE', 'message': 'fixture lookup error'},
        503));
    await first;
    await tester.pumpAndSettle();
    expect(find.byType(PendingScreen), findsOneWidget);
    expect(find.byType(WithdrawFailScreen), findsNothing);
    expect(find.text('조회 오류'), findsOneWidget);
    expect(word('fixture lookup error'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
  testWidgets(
      'M40 same original recovery uses GET then POST and refreshes reads before result',
      (tester) async {
    late TransferAttempt prepared;
    var posts = 0;
    var gets = 0;
    final queries = RefreshQueries();
    final api = isolatedApi((r) {
      if (r.method == 'GET') {
        gets++;
        return transferJson(readReceipt(prepared.original!));
      }
      posts++;
      return posts == 1
          ? transferJson({'code': 'FDS_UNAVAILABLE', 'message': 'hold'}, 503)
          : transferJson(receiptJson(prepared.requestNo, '완료'));
    }, queries: queries);
    prepared = await withdrawal(api);
    await api.submit(prepared, accountPassword: '1234');
    await api.lookup(prepared.requestNo, accountId: 123);
    await openPending(
        tester, PendingScreen(deal: pendingDeal(prepared), api: api));
    final dynamic state = tester.state(find.byType(PendingScreen));
    final recovery = state.onCheck(recover: true);
    await tester.pumpAndSettle();
    expect(find.byType(PasswordCheckScreen), findsOneWidget);
    expect(posts, 1); // FDS hold has not authenticated the password.
    final dynamic password = tester.state(find.byType(PasswordCheckScreen));
    for (final digit in '1234'.split('')) {
      password.onNumber(digit);
    }
    await tester.pumpAndSettle();
    await recovery;
    await tester.pumpAndSettle();
    expect(posts, 2);
    expect(gets, 3);
    expect(find.byType(WithdrawDoneScreen), findsOneWidget);
    expect(queries.reads, ['balance:123', 'history:123', 'detail:TX-fixture']);
    expect(word('TX-fixture'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
  testWidgets('M40 no original disables POST but still permits status GET',
      (tester) async {
    final source =
        await withdrawal(isolatedApi((_) => throw StateError('no HTTP')));
    final api = isolatedApi((r) {
      expect(r.method, 'GET');
      return transferJson(readReceipt(source.original!));
    });
    await openPending(
        tester, PendingScreen(deal: pendingDeal(source), api: api));
    var button =
        tester.widget<AppButton>(find.widgetWithText(AppButton, '동일 요청 복구'));
    expect(button.onTap, isNull);
    final dynamic state = tester.state(find.byType(PendingScreen));
    await state.onCheck();
    await tester.pumpAndSettle();
    button =
        tester.widget<AppButton>(find.widgetWithText(AppButton, '동일 요청 복구'));
    expect(button.onTap, isNull);
    expect(word('처리중'), findsOneWidget);
  });
  testWidgets(
      'M40 expired session and different customer hide all old financial fields',
      (tester) async {
    final api = isolatedApi((_) => throw StateError('no HTTP'));
    final source = await withdrawal(api);
    await openPending(
        tester, PendingScreen(deal: pendingDeal(source), api: api));
    expect(word(source.requestNo), findsOneWidget);
    Session.clear();
    await tester.pumpAndSettle();
    expect(word(source.requestNo), findsNothing);
    expect(word('110-123'), findsNothing);
    Session.accessToken = testCustomerToken(8);
    await tester.pumpAndSettle();
    expect(word(source.requestNo), findsNothing);
    Session.accessToken = testCustomerToken();
    await tester.pumpAndSettle();
    expect(word(source.requestNo), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
  testWidgets('M40 ignores in-flight response after member switch',
      (tester) async {
    final gate = Completer<http.Response>();
    final api = isolatedApi((_) => gate.future);
    final source = await withdrawal(api);
    await openPending(
        tester, PendingScreen(deal: pendingDeal(source), api: api));
    final dynamic state = tester.state(find.byType(PendingScreen));
    final Future<void> checking = state.onCheck();
    await tester.pump();
    Session.accessToken = testCustomerToken(8);
    gate.complete(transferJson(readReceipt(source.original!, '완료')));
    await checking;
    await tester.pumpAndSettle();
    expect(word(source.requestNo), findsNothing);
    expect(find.byType(WithdrawDoneScreen), findsNothing);
    expect(tester.takeException(), isNull);
  });
  testWidgets(
      'confirmation double click opens only one existing password screen',
      (tester) async {
    await openPending(
        tester, DepositCheckScreen(account: Sample.accounts[0], amount: 100,
          queries: RefreshQueries(),
          api: isolatedApi((_) => throw StateError('PIN entry must not transmit')),
          depositReference: 'explicit-isolated-approval'));
    final dynamic state = tester.state(find.byType(DepositCheckScreen));
    final Future<void> first = state.onSend();
    await state.onSend();
    await tester.pumpAndSettle();
    expect(find.byType(PasswordCheckScreen), findsOneWidget);
    Navigator.of(tester.element(find.byType(PasswordCheckScreen))).pop();
    await tester.pumpAndSettle();
    await first;
    expect(tester.takeException(), isNull);
  });
}
