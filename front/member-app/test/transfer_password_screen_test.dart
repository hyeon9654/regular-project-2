import 'dart:async';
import 'package:flutter_test/flutter_test.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'transfer_pending_test.dart' show openPending;
import 'transfer_recovery_test.dart' show testCustomerToken;
import 'widget_test.dart' show loadFont, word;

void enter(dynamic state, String input) {
  for (final digit in input.split('')) {
    state.onNumber(digit);
  }
}

void main() {
  setUpAll(loadFont);
  setUp(() {
    Session.accessToken = testCustomerToken();
  });
  tearDown(Session.clear);
  for (final title in ['입금', '출금', '이체']) {
    testWidgets(
        '$title: real mode uses transient transaction input, not Sample precheck',
        (tester) async {
      final values = <String>[];
      await openPending(
          tester,
          PasswordCheckScreen(
              title: title,
              account: Account(
                  id: 123,
                  no: '110-private',
                  name: '계좌',
                  balance: null,
                  readOnly: true),
              exampleMode: false,
              onDone: (input) async {
                values.add(input);
                if (values.length == 1)
                  throw ApiError('ACCOUNT_PASSWORD_MISMATCH', '계좌 비밀번호 오류');
              }));
      final dynamic state = tester.state(find.byType(PasswordCheckScreen));
      enter(state, '9999');
      await tester.pumpAndSettle();
      expect(values, ['9999']);
      expect(state.pin, '');
      expect(word('계좌 비밀번호 오류'), findsOneWidget);
      expect(Session.customerId, '7');
      enter(state, '1234');
      await tester.pumpAndSettle();
      expect(values, ['9999', '1234']);
      expect(state.pin, '');
      expect(state.busy, false);
      expect(tester.takeException(), isNull);
    });
  }
  testWidgets(
      'lock, store failure and verification busy remain distinct; double click suppressed',
      (tester) async {
    var calls = 0;
    var gate = Completer<void>();
    await openPending(
        tester,
        PasswordCheckScreen(
            title: '출금',
            account: Account(
                id: 123,
                no: '110-private',
                name: '계좌',
                balance: null,
                readOnly: true),
            exampleMode: false,
            onDone: (_) async {
              calls++;
              await gate.future;
            }));
    final dynamic state = tester.state(find.byType(PasswordCheckScreen));
    for (final code in [
      'ACCOUNT_PASSWORD_LOCKED',
      'ACCOUNT_AUTH_UNAVAILABLE',
      'ACCOUNT_AUTH_BUSY'
    ]) {
      enter(state, '1234');
      enter(state, '9999');
      await tester.pump();
      expect(
          calls,
          [
                'ACCOUNT_PASSWORD_LOCKED',
                'ACCOUNT_AUTH_UNAVAILABLE',
                'ACCOUNT_AUTH_BUSY'
              ].indexOf(code) +
              1);
      expect(state.pin, '');
      expect(state.busy, true);
      gate.completeError(ApiError(code, code));
      await tester.pumpAndSettle();
      expect(word(code), findsOneWidget);
      expect(state.pin, '');
      expect(state.busy, false);
      gate = Completer<void>();
    }
  });
  testWidgets(
      'member change clears input, hides former account and blocks submission',
      (tester) async {
    var calls = 0;
    await openPending(
        tester,
        PasswordCheckScreen(
            title: '출금',
            account: Account(
                id: 123,
                no: '110-private',
                name: '계좌',
                balance: null,
                readOnly: true),
            exampleMode: false,
            onDone: (_) async {
              calls++;
            }));
    final dynamic state = tester.state(find.byType(PasswordCheckScreen));
    enter(state, '12');
    Session.accessToken = testCustomerToken(8);
    await tester.pumpAndSettle();
    expect(state.pin, '');
    expect(find.textContaining('110-private'), findsNothing);
    enter(state, '1234');
    await tester.pumpAndSettle();
    expect(calls, 0);
    expect(tester.takeException(), isNull);
  });
}
