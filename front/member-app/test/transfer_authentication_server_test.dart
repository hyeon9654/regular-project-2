// 기존 실행기 --flutter-auth 전용. 실제 회원가입/로그인 및 운영 승인 검증이 아니다.
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';

class AuthFixtureTransport extends http.BaseClient {
  final delegate = http.Client();
  final passwordPresent = <bool>[];
  Completer<void>? responseGate;
  Completer<void>? received;
  @override
  Future<http.StreamedResponse> send(http.BaseRequest request) async {
    if (request.method == 'POST' && request is http.Request) {
      passwordPresent.add(
          (jsonDecode(request.body) as Map).containsKey('accountPassword'));
    }
    final response = await delegate.send(request);
    if (responseGate != null) {
      received!.complete();
      await responseGate!.future;
    }
    return response;
  }

  @override
  void close() => delegate.close();
}

void main() {
  final env = Platform.environment;
  final enabled = env['FINK_AUTH_URL'] != null;
  group('actual Flutter HTTP / real BCrypt, Redis, PostgreSQL and mTLS', () {
    late TransferApi api;
    late AuthFixtureTransport transport;
    late Client connection;
    HttpOverrides? previous;
    Future<Map<String, dynamic>> control(String action) async {
      final response = await http.post(
          Uri.parse('${env['FINK_AUTH_CONTROL_URL']}/$action'),
          headers: {'X-Fixture-Control': env['FINK_AUTH_CONTROL_KEY']!});
      expect(response.statusCode, 200);
      return jsonDecode(response.body) as Map<String, dynamic>;
    }

    Future<TransferAttempt> prepare() =>
        api.prepare(accountId: 1, requestType: '출금', amount: '2');
    Future<void> oneLedger(String no) async {
      expect(
          await control('counts/$no'), {'links': 1, 'entries': 1, 'copies': 1});
    }

    setUp(() async {
      previous = HttpOverrides.current;
      HttpOverrides.global = null;
      Session.accessToken = env['FINK_AUTH_TOKEN']!;
      transport = AuthFixtureTransport();
      connection = Client(url: env['FINK_AUTH_URL']!, transport: transport);
      api = TransferApi.isolated(
          connection: connection, store: MemoryTransferRecoveryStore());
      await control('unlock');
    });
    tearDown(() {
      transport.close();
      Session.clear();
      HttpOverrides.global = previous;
    });
    test(
        'wrong password: same original retries; completed replay needs no password; real reads refresh',
        () async {
      final prepared = await prepare();
      final wrong = await api.submit(prepared, accountPassword: '9999');
      expect(wrong.code, 'ACCOUNT_PASSWORD_MISMATCH');
      expect(wrong.passwordRequired, true);
      expect(wrong.isFinal, false);
      expect(Session.customerId, '7');
      expect(await control('counts/${prepared.requestNo}'),
          {'links': 0, 'entries': 0, 'copies': 0});
      final repaired = await api.recover(prepared.requestNo,
          accountId: 1, accountPassword: '1234');
      expect(repaired.status, '완료');
      expect(repaired.receipt!.resultTxNo, isNotEmpty);
      expect(repaired.original!.jsonBody, prepared.original!.jsonBody);
      expect(repaired.original!.jsonBody, isNot(contains('accountPassword')));
      await api.recover(prepared.requestNo, accountId: 1);
      expect(transport.passwordPresent, [true, true]);
      await oneLedger(prepared.requestNo);
      final queries = AccountApi(useServer: true, connection: connection);
      final accounts = await queries.readAccounts();
      final account = accounts.firstWhere((a) => a.id == 1);
      await queries.readBalance(account);
      final history = await queries.readDeals(account, '전체', 0, 20);
      final deal =
          history.firstWhere((d) => d.txNo == repaired.receipt!.resultTxNo);
      final detail = await queries.readDetail(deal);
      expect(detail.accountId, 1);
      expect(detail.amount, -2);
      expect(account.copyBalance!.txNo, detail.txNo);
    });
    test('five failures lock; test-only unlock permits same request recovery',
        () async {
      final prepared = await prepare();
      var result = await api.submit(prepared, accountPassword: '9999');
      for (var i = 1; i < 5; i++) {
        result = await api.recover(prepared.requestNo,
            accountId: 1, accountPassword: '9999');
      }
      expect(result.issue, TransferIssue.accountLocked);
      result = await api.recover(prepared.requestNo,
          accountId: 1, accountPassword: '1234');
      expect(result.issue, TransferIssue.accountLocked);
      expect(await control('counts/${prepared.requestNo}'),
          {'links': 0, 'entries': 0, 'copies': 0});
      await control(
          'unlock'); // expiration was separately verified in backend tests.
      expect(
          (await api.recover(prepared.requestNo,
                  accountId: 1, accountPassword: '1234'))
              .status,
          '완료');
      await oneLedger(prepared.requestNo);
    });
    for (final item in [
      ('store-fail', 'store-restore', TransferIssue.accountAuthUnavailable),
      ('busy', 'unlock', TransferIssue.accountAuthBusy)
    ]) {
      test('${item.$1}: unavailable/busy is pending, restored input recovers',
          () async {
        final prepared = await prepare();
        await control(item.$1);
        try {
          final result = await api.submit(prepared, accountPassword: '1234');
          expect(result.issue, item.$3);
          expect(result.passwordRequired, true);
          expect(result.isFinal, false);
        } finally {
          await control(item.$2);
        }
        expect(
            (await api.recover(prepared.requestNo,
                    accountId: 1, accountPassword: '1234'))
                .status,
            '완료');
        await oneLedger(prepared.requestNo);
      });
    }
    test(
        'DB2 committed / DB1 copy failure recovers with no password and no duplicate debit',
        () async {
      final prepared = await prepare();
      await control('copy-fail');
      try {
        final result = await api.submit(prepared, accountPassword: '1234');
        expect(result.code, 'RESULT_UNCONFIRMED');
        expect(result.passwordRequired, false);
        expect(await control('counts/${prepared.requestNo}'),
            {'links': 1, 'entries': 1, 'copies': 0});
      } finally {
        await control('copy-restore');
      }
      final results = await Future.wait([
        api.recover(prepared.requestNo, accountId: 1),
        api.recover(prepared.requestNo, accountId: 1),
      ]);
      expect(results.every((r) => r.status == '완료'), true);
      expect(transport.passwordPresent, [true, false]);
      await oneLedger(prepared.requestNo);
    });
    test(
        'parallel click is one request; member switch discards late success; relogin reads it',
        () async {
      final prepared = await prepare();
      transport.responseGate = Completer<void>();
      transport.received = Completer<void>();
      final one = api.submit(prepared, accountPassword: '1234');
      final two = api.submit(prepared, accountPassword: '9999');
      final expectations = Future.wait([
        expectLater(one, throwsA(isA<ApiError>())),
        expectLater(two, throwsA(isA<ApiError>()))
      ]);
      await transport.received!.future;
      Session.accessToken = env['FINK_AUTH_OTHER_TOKEN']!;
      transport.responseGate!.complete();
      await expectations;
      transport.responseGate = null;
      await expectLater(
          api.stored(prepared.requestNo), throwsA(isA<ApiError>()));
      Session.accessToken = env['FINK_AUTH_TOKEN']!;
      expect(
          (await api.recover(prepared.requestNo, accountId: 1)).status, '완료');
      expect(transport.passwordPresent, [true]);
      await oneLedger(prepared.requestNo);
    });
    test(
        'common send supports isolated deposit and transfer using existing fixture approvals only',
        () async {
      final account = Account(
          id: 1, no: '110-1000', name: '계좌', balance: null, readOnly: true);
      final deposit = await api.send(
          account: account,
          type: '입금',
          amount: 300,
          depositReference: 'AUTH-TEST-APPROVAL',
          accountPassword: '1234');
      expect(deposit.status, '완료');
      expect(deposit.queryWarning, '');
      final transfer = await api.send(
          account: account,
          type: '이체',
          amount: 2,
          to: Receiver('110-2000', '테스트 수신'),
          accountPassword: '1234');
      expect(transfer.status, '완료');
      expect(transfer.queryWarning, '');
      await oneLedger(deposit.requestNo);
      await oneLedger(transfer.requestNo);
    });
  }, skip: enabled ? false : '기존 격리 실행기 --flutter-auth 환경에서만 실행합니다');
}
