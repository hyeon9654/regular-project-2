import 'dart:async';
import 'dart:convert';
import 'package:flutter_test/flutter_test.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/session.dart';
import 'transfer_recovery_test.dart'
    show
        isolatedApi,
        withdrawal,
        testCustomerToken,
        transferJson,
        receiptJson,
        readReceipt;

void main() {
  setUp(() {
    Session.accessToken = testCustomerToken();
  });
  tearDown(Session.clear);

  test(
      'fresh submission requires transient password; original and store never contain it',
      () async {
    var calls = 0;
    final api = isolatedApi((r) {
      calls++;
      return transferJson(null);
    });
    final prepared = await withdrawal(api, '999999999999999999');
    for (final input in <String?>[null, '', '123', 'abcd', '12345']) {
      await expectLater(api.submit(prepared, accountPassword: input),
          throwsA(isA<ApiError>()));
    }
    expect(calls, 0);
    expect((await api.stored(prepared.requestNo))!.attempted, false);
    expect(prepared.original!.jsonBody.contains('accountPassword'), false);
  });

  test(
      'wrong password preserves session and original; same request accepts fresh input',
      () async {
    late TransferAttempt prepared;
    final bodies = <Map<String, dynamic>>[];
    final api = isolatedApi((r) {
      if (r.method == 'GET')
        return transferJson(readReceipt(prepared.original!));
      final body = jsonDecode(r.body) as Map<String, dynamic>;
      bodies.add(body);
      if (bodies.length == 1)
        return transferJson(
            {'code': 'ACCOUNT_PASSWORD_MISMATCH', 'message': '비밀번호 오류'}, 403);
      return transferJson(receiptJson(prepared.requestNo, '완료'));
    });
    prepared = await withdrawal(api);
    final token = Session.accessToken;
    final failed = await api.submit(prepared, accountPassword: '9999');
    expect(failed.issue, TransferIssue.accountPassword);
    expect(failed.passwordRequired, true);
    expect(failed.isFinal, false);
    expect(Session.accessToken, token);
    await expectLater(api.recover(prepared.requestNo, accountId: 123),
        throwsA(isA<ApiError>()));
    expect(bodies.length, 1);
    final repaired = await api.recover(prepared.requestNo,
        accountId: 123, accountPassword: '1234');
    expect(repaired.status, '완료');
    expect(repaired.passwordRequired, false);
    expect(bodies[0].remove('accountPassword'), '9999');
    expect(bodies[1].remove('accountPassword'), '1234');
    expect(bodies[0], bodies[1]);
    expect((await api.stored(prepared.requestNo))!.original!.jsonBody,
        prepared.original!.jsonBody);
    await api.recover(prepared.requestNo, accountId: 123);
    expect(bodies.length, 2);
  });

  for (final item in [
    ('ACCOUNT_PASSWORD_REQUIRED', 400, TransferIssue.accountPassword),
    ('ACCOUNT_PASSWORD_MISMATCH', 403, TransferIssue.accountPassword),
    ('ACCOUNT_PASSWORD_LOCKED', 423, TransferIssue.accountLocked),
    ('ACCOUNT_AUTH_UNAVAILABLE', 503, TransferIssue.accountAuthUnavailable),
    ('ACCOUNT_AUTH_BUSY', 409, TransferIssue.accountAuthBusy),
  ]) {
    test('${item.$1}: exact code/status stays pending and survives GET',
        () async {
      late TransferAttempt prepared;
      final api = isolatedApi((r) => r.method == 'GET'
          ? transferJson(readReceipt(prepared.original!))
          : transferJson({'code': item.$1, 'message': item.$1}, item.$2));
      prepared = await withdrawal(api);
      final failed = await api.submit(prepared, accountPassword: '1234');
      expect(failed.issue, item.$3);
      expect(failed.passwordRequired, true);
      expect(failed.status, '처리중');
      expect(failed.isFinal, false);
      final checked = await api.lookup(prepared.requestNo, accountId: 123);
      expect(checked.passwordRequired, true);
      expect(checked.issue, item.$3);
      expect(api.canRecover(checked), true);
    });
  }

  test('FDS pending is not password approval and requires reentry after GET',
      () async {
    late TransferAttempt prepared;
    var posts = 0;
    final api = isolatedApi((r) {
      if (r.method == 'GET')
        return transferJson(readReceipt(prepared.original!));
      posts++;
      return transferJson({'code': 'FDS_PENDING', 'message': 'FDS 보류'}, 503);
    });
    prepared = await withdrawal(api);
    final held = await api.submit(prepared, accountPassword: '1234');
    expect(held.issue, TransferIssue.processing);
    expect(held.passwordRequired, true);
    expect(held.message, contains('아직 검증되지 않았습니다'));
    await expectLater(api.recover(prepared.requestNo, accountId: 123),
        throwsA(isA<ApiError>()));
    expect(posts, 1);
    await api.recover(prepared.requestNo,
        accountId: 123, accountPassword: '5678');
    expect(posts, 2);
  });

  test('unknown dispatch and confirmed copy recovery never resend a password',
      () async {
    late TransferAttempt prepared;
    final bodies = <String>[];
    final api = isolatedApi((r) {
      if (r.method == 'GET')
        return transferJson(readReceipt(prepared.original!));
      bodies.add(r.body);
      if (bodies.length == 1) throw StateError('lost response');
      return transferJson(receiptJson(prepared.requestNo, '완료'));
    });
    prepared = await withdrawal(api, '999999999999999999');
    final uncertain = await api.submit(prepared, accountPassword: '1234');
    expect(uncertain.passwordRequired, false);
    expect(bodies[0], contains('"amount":999999999999999999'));
    await api.recover(prepared.requestNo,
        accountId: 123, accountPassword: '9999');
    expect(bodies[1], prepared.original!.jsonBody);
    expect(bodies[1].contains('accountPassword'), false);
  });

  test('mismatched status cannot establish safe password reentry', () async {
    final api = isolatedApi((r) => transferJson(
        {'code': 'ACCOUNT_PASSWORD_LOCKED', 'message': 'wrong status'}, 500));
    final row =
        await api.submit(await withdrawal(api), accountPassword: '1234');
    expect(row.passwordRequired, false);
    expect(row.isFinal, false);
  });

  test(
      'duplicate submission shares one transient request and member switch discards late reply',
      () async {
    var posts = 0;
    final gate = Completer<dynamic>();
    final api = isolatedApi((r) async {
      posts++;
      return await gate.future;
    });
    final prepared = await withdrawal(api);
    final one = api.submit(prepared, accountPassword: '1234');
    final two = api.submit(prepared, accountPassword: '9999');
    await Future<void>.delayed(Duration.zero);
    expect(posts, 1);
    Session.accessToken = testCustomerToken(8);
    gate.complete(transferJson(receiptJson(prepared.requestNo)));
    await expectLater(one, throwsA(isA<ApiError>()));
    await expectLater(two, throwsA(isA<ApiError>()));
  });
}
