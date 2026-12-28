import 'dart:async';
import 'dart:convert';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';

// HTTP 모의 테스트 전용 토큰. 서명 검증/실제 로그인 검증을 대신하지 않는다.
String testCustomerToken([int member = 7, String role = 'CUSTOMER']) {
  String encode(Object value) =>
      base64Url.encode(utf8.encode(jsonEncode(value))).replaceAll('=', '');
  return '${encode({'alg': 'HS256', 'typ': 'JWT'})}.${encode({
        'sub': '$member',
        'role': role,
        'exp': DateTime.now().millisecondsSinceEpoch ~/ 1000 + 600
      })}.fixture-only';
}

http.Response transferJson(Object? value, [int code = 200]) =>
    http.Response(jsonEncode(value), code,
        headers: {'content-type': 'application/json; charset=utf-8'});
Map<String, Object?> receiptJson(String requestNo, [String status = '처리중']) => {
      'requestNo': requestNo,
      'status': status,
      'resultTxNo': status == '완료' ? 'TX-fixture' : null,
      'createdAt': '2026-12-01T09:00:00',
      'processedAt': status == '처리중' ? null : '2026-12-01T09:00:02',
    };
Map<String, Object?> readReceipt(TransferOriginal original,
        [String status = '처리중']) =>
    {
      ...receiptJson(original.requestNo, status),
      'accountId': original.accountId,
      'requestType': original.requestType,
      'amount': int.parse(original.amount),
      if (original.toAccountNo != null) 'toAccountNo': original.toAccountNo,
    };
TransferApi isolatedApi(FutureOr<http.Response> Function(http.Request) handler,
        {TransferRecoveryStore? store, AccountApi? queries}) =>
    TransferApi.isolated(
        connection: Client(
            url: 'http://127.0.0.1:19402',
            transport: MockClient((r) async => await handler(r))),
        store: store ?? MemoryTransferRecoveryStore(),
        queries: queries);
Future<TransferAttempt> withdrawal(TransferApi api, [String amount = '100']) =>
    api.prepare(accountId: 123, requestType: '출금', amount: amount);
Deal pendingDeal(TransferAttempt attempt) => Deal(
    accountId: attempt.accountId,
    ownerId: '7',
    accountNo: '110-123',
    type: '출금',
    name: '출금',
    amount: -100,
    status: '처리중',
    requestNo: attempt.requestNo,
    at: DateTime(2026, 12, 1, 9));

class FailingStore extends MemoryTransferRecoveryStore {
  int saves = 0;
  int failAt;
  FailingStore(this.failAt);
  @override
  Future<void> save(TransferAttempt attempt) async {
    if (++saves == failAt) throw StateError('fixture store unavailable');
    await super.save(attempt);
  }
}

class RefreshQueries extends AccountApi {
  final bool fail;
  final List<String> reads = [];
  RefreshQueries({this.fail = false}) : super(useServer: true);
  @override
  Future<void> readBalance(Account account) async {
    reads.add('balance:${account.id}');
    if (fail) throw ApiError('BALANCE_COPY_UNAVAILABLE', 'fixture');
    account.balance = 900;
    account.copyBalance = CopyBalance(
        accountId: account.id,
        entryId: 9,
        balanceAfter: 900,
        txNo: 'TX-later',
        occurredAt: DateTime(2026, 12, 1),
        copiedAt: DateTime(2026, 12, 2),
        source: 'DB1_COPY');
  }

  @override
  Future<List<Deal>> readDeals(
      Account account, String type, int page, int size) async {
    reads.add('history:${account.id}');
    if (fail) throw ApiError('HISTORY_UNAVAILABLE', 'fixture');
    return [];
  }

  @override
  Future<Deal> readDetail(Deal deal) async {
    reads.add('detail:${deal.txNo}');
    if (fail) throw ApiError('HISTORY_UNAVAILABLE', 'fixture');
    return deal.copy(after: 999, at: DateTime(2026, 12, 1, 9, 0, 1));
  }
}

class PausedReadStore extends MemoryTransferRecoveryStore {
  final gate = Completer<void>();
  bool paused = false;
  @override
  Future<TransferAttempt?> read(String owner, String requestNo) async {
    if (paused) await gate.future;
    return super.read(owner, requestNo);
  }
}

void main() {
  setUp(() {
    Session.accessToken = testCustomerToken();
  });
  tearDown(Session.clear);

  test(
      'old customer GET success or 401 cannot leak data or clear the new session',
      () async {
    for (final status in [200, 401]) {
      Session.accessToken = testCustomerToken();
      final gate = Completer<http.Response>();
      final connection = Client(
          url: 'http://127.0.0.1:19402',
          transport: MockClient((_) => gate.future));
      final reading = connection.get('/api/customer/transfers/RQ-old');
      Session.accessToken = testCustomerToken(8);
      final newToken = Session.accessToken;
      gate.complete(transferJson({'message': 'old customer payload'}, status));
      await expectLater(
          reading,
          throwsA(isA<ApiError>()
              .having((e) => e.code, 'code', 'SESSION_CHANGED')));
      expect(Session.accessToken, newToken);
    }
  });

  test('request numbers are new, unpredictable and within backend length', () {
    final numbers = List.generate(500, (_) => transferApi.makeRequestNo());
    expect(numbers.toSet().length, 500);
    expect(numbers.every((n) => n.length <= 30 && n.startsWith('RQ-')), isTrue);
  });
  test('legacy check adapter exposes lookup errors without confirmed rejection',
      () async {
    final api = isolatedApi((_) => transferJson(
        {'code': 'RESOURCE_NOT_FOUND', 'message': 'lookup failed'}, 404));
    final prepared = await withdrawal(api);
    await expectLater(
        api.check(pendingDeal(prepared)),
        throwsA(isA<ApiError>()
            .having((e) => e.code, 'code', 'RESOURCE_NOT_FOUND')));
    expect((await api.stored(prepared.requestNo))!.isFinal, isFalse);
  });
  test('original keeps all 18 digits and only type-specific optional fields',
      () {
    final deposit = TransferOriginal(
        requestNo: 'RQ-large',
        accountId: 123,
        requestType: '입금',
        amount: '999999999999999999',
        depositReference: 'fixture-reference');
    expect(deposit.jsonBody, contains('"amount":999999999999999999'));
    expect(deposit.jsonBody, isNot(contains('"amount":"')));
    expect(jsonDecode(deposit.jsonBody)['toAccountNo'], isNull);
    final transfer = TransferOriginal(
        requestNo: 'RQ-transfer',
        accountId: 123,
        requestType: '이체',
        amount: '1',
        toAccountNo: '110-recipient');
    expect(transfer.jsonBody, contains('110-recipient'));
    expect(transfer.jsonBody, isNot(contains('depositReference')));
  });
  test(
      'invalid original is rejected before save or HTTP; approval is never fabricated',
      () async {
    final api = isolatedApi((_) => throw StateError('no HTTP'));
    for (final amount in ['0', '-1', '1.5', '001', '1000000000000000000']) {
      await expectLater(withdrawal(api, amount), throwsA(isA<ApiError>()));
    }
    await expectLater(
        api.prepare(accountId: 123, requestType: '입금', amount: '1', depositReference: ' '),
        throwsA(isA<ApiError>()));
    await expectLater(
        api.prepare(accountId: 123, requestType: '이체', amount: '1'),
        throwsA(isA<ApiError>()));
    expect(await api.pending(), isEmpty);
    // 승인번호 없는 입금은 되고 , 요청에도 승인번호를 만들어 넣지 않는다
    final deposit = await api.prepare(accountId: 123, requestType: '입금', amount: '1');
    expect(deposit.original!.jsonBody.contains('depositReference'), false);
  });
  test(
      'prepare duplicate click/reentry reuses original; different intent cannot replace it',
      () async {
    final api =
        isolatedApi((_) => throw StateError('prepare does not transmit'));
    final rows = await Future.wait([withdrawal(api), withdrawal(api)]);
    expect(rows[0].requestNo, rows[1].requestNo);
    expect(
        (await withdrawal(api)).original!.jsonBody, rows[0].original!.jsonBody);
    await expectLater(
        withdrawal(api, '200'),
        throwsA(isA<ApiError>()
            .having((e) => e.code, 'code', 'UNRESOLVED_TRANSACTION')));
    final api2 = isolatedApi((_) => throw StateError('no HTTP'));
    final first = withdrawal(api2);
    final different = withdrawal(api2, '300');
    await first;
    await expectLater(different, throwsA(isA<ApiError>()));
  });
  test(
      'original and attempted marker exist before HTTP; duplicate submits share one POST',
      () async {
    final delayed = Completer<http.Response>();
    final store = MemoryTransferRecoveryStore();
    var posts = 0;
    late TransferApi api;
    api = isolatedApi((r) async {
      posts++;
      final no = jsonDecode(r.body)['requestNo'] as String;
      final saved = await store.read(api.owner, no);
      expect(saved!.attempted, isTrue);
      expect(saved.original!.jsonBody, r.body);
      return delayed.future;
    }, store: store);
    final prepared = await withdrawal(api);
    final first = api.submit(prepared, accountPassword: '1234');
    final duplicate = api.submit(prepared, accountPassword: '1234');
    await Future<void>.delayed(Duration.zero);
    expect(posts, 1);
    delayed.complete(transferJson(receiptJson(prepared.requestNo)));
    await Future.wait([first, duplicate]);
    await api.submit(prepared, accountPassword: '1234');
    expect(posts, 1);
  });
  test(
      'response loss keeps original; GET is read-only; explicit recovery posts identical body',
      () async {
    var posts = 0;
    var gets = 0;
    final bodies = <String>[];
    late TransferAttempt prepared;
    final api = isolatedApi((r) {
      if (r.method == 'GET') {
        gets++;
        return transferJson(readReceipt(prepared.original!));
      }
      posts++;
      bodies.add(r.body);
      if (posts == 1)
        throw http.ClientException('lost response after server processing');
      return transferJson(receiptJson(prepared.requestNo, '완료'));
    });
    prepared = await withdrawal(api);
    final lost = await api.submit(prepared, accountPassword: '1234');
    expect(lost.issue, TransferIssue.uncertain);
    expect(lost.status, '처리중');
    expect(lost.receipt, isNull);
    expect((await withdrawal(api)).requestNo, prepared.requestNo);
    await api.lookup(prepared.requestNo, accountId: 123);
    expect(posts, 1);
    final recovered = await api.recover(prepared.requestNo, accountId: 123);
    expect(posts, 2);
    expect(gets, 2);
    final authenticated = jsonDecode(bodies[0]) as Map;
    expect(authenticated.remove('accountPassword'), '1234');
    expect(authenticated, jsonDecode(bodies[1]));
    expect(bodies[1], prepared.original!.jsonBody);
    expect(recovered.receipt!.resultTxNo, 'TX-fixture');
    expect(recovered.receipt!.createdAt, DateTime(2026, 12, 1, 9));
    expect(recovered.receipt!.processedAt, DateTime(2026, 12, 1, 9, 0, 2));
    await api.recover(prepared.requestNo, accountId: 123);
    await api.submit(prepared, accountPassword: '1234');
    expect(posts, 2);
    expect((await withdrawal(api)).requestNo, isNot(prepared.requestNo));
  });
  final errors = {
    'FDS_PENDING': TransferIssue.processing,
    'FDS_UNAVAILABLE': TransferIssue.processing,
    'RESULT_UNCONFIRMED': TransferIssue.uncertain,
    'LEDGER_COPY_MISMATCH': TransferIssue.mismatch,
    'REQUEST_CONFLICT': TransferIssue.conflict,
    'TRANSFER_STORE_NOT_READY': TransferIssue.storage,
    'INTERNAL_SERVER_ERROR': TransferIssue.uncertain,
    'INVALID_AMOUNT': TransferIssue.validation,
    'INVALID_INPUT': TransferIssue.validation,
    'INSUFFICIENT_FUNDS': TransferIssue.business,
    'WITHDRAWAL_RESTRICTED': TransferIssue.business,
    'DEPOSIT_NOT_APPROVED': TransferIssue.business,
  };
  for (final entry in errors.entries) {
    test('${entry.key} does not become a confirmed rejection', () async {
      final businessError = entry.value == TransferIssue.business;
      var lookups = 0;
      final api = isolatedApi((r) {
        if (r.method == 'GET') {
          lookups++;
          return transferJson({'code': 'INTERNAL_SERVER_ERROR'}, 503);
        }
        return transferJson({'code': entry.key, 'message': 'fixture'}, 503);
      });
      final row = await api.submit(await withdrawal(api), accountPassword: '1234');
      expect(row.issue, businessError ? TransferIssue.queryFailed : entry.value);
      expect(lookups, businessError ? 1 : 0);
      expect(row.isFinal, isFalse);
      expect(row.status, '처리중');
      expect(row.receipt, isNull);
      if (businessError) {
        await expectLater(
            withdrawal(api, '200'),
            throwsA(isA<ApiError>()
                .having((e) => e.code, 'code', 'UNRESOLVED_TRANSACTION')));
      }
    });
  }
  test('평가 완료 보류는 상태 조회 뒤에도 유지되고 원장을 다시 요청하지 않는다', () async {
    late TransferAttempt prepared;
    var posts = 0;
    final api = isolatedApi((request) {
      if (request.method == 'POST') {
        posts++;
        return transferJson({'code': 'FDS_HELD', 'message': '검토가 필요한 거래로 확인되어 거래가 보류되었습니다'}, 409);
      }
      return transferJson(readReceipt(prepared.original!, '처리중'));
    });
    prepared = await withdrawal(api);
    final held = await api.submit(prepared, accountPassword: '1234');
    expect(held.code, 'FDS_HELD');
    expect(held.issue, TransferIssue.processing);
    expect(held.isFinal, isFalse);
    expect(held.passwordRequired, isFalse);
    final checked = await api.recover(prepared.requestNo, accountId: 123);
    expect(checked.code, 'FDS_HELD');
    expect(checked.message, held.message);
    expect(api.canRecover(checked), isFalse);
    expect(posts, 1);
  });
  test('unready server rejects before acceptance, leaving no false pending transaction', () async {
    final requestBodies = <Map<String, dynamic>>[];
    final api = TransferApi(
      enableWrites: true,
      store: MemoryTransferRecoveryStore(),
      connection: Client(url: 'http://localhost:8080', transport: MockClient((request) async {
        expect(request.method, 'POST');
        expect(request.url.path, '/api/customer/transfers');
        final body = jsonDecode(request.body) as Map<String, dynamic>;
        requestBodies.add(body);
        if (requestBodies.length == 1) {
          return transferJson({'code': 'TRANSFER_STORE_NOT_READY', 'message': 'unready'}, 503);
        }
        return transferJson({'code': 'FDS_PENDING', 'message': 'held'}, 503);
      })),
    );
    final account = Account(id: 123, no: '110-123', name: '계좌', balance: 1000, readOnly: true);
    await expectLater(
      api.send(account: account, type: '출금', amount: 100, accountPassword: '1234'),
      throwsA(isA<ApiError>().having((error) => error.code, 'code', 'TRANSFER_STORE_NOT_READY')),
    );
    expect(await api.pending(), isEmpty);
    final held = await api.send(account: account, type: '출금', amount: 200, accountPassword: '1234');
    expect(held.status, '처리중');
    expect(requestBodies.last['amount'], 200);
    expect(requestBodies.last['requestNo'], isNot(requestBodies.first['requestNo']));
  });
  for (final status in ['거절', '완료']) {
    test('business error resolves only after GET confirms $status', () async {
      late TransferAttempt prepared;
      final methods = <String>[];
      final api = isolatedApi((r) {
        methods.add(r.method);
        if (r.method == 'POST') {
          return transferJson(
              {'code': 'INSUFFICIENT_FUNDS', 'message': 'fixture'}, 409);
        }
        return transferJson(readReceipt(prepared.original!, status));
      });
      prepared = await withdrawal(api);
      final result = await api.submit(prepared, accountPassword: '1234');
      expect(methods, ['POST', 'GET']);
      expect(result.status, status);
      expect(result.isFinal, isTrue);
      expect(result.code, status == '거절' ? 'INSUFFICIENT_FUNDS' : '');
    });
  }

  test('입금 복구 중 승인 거절을 확인하면 신규 입금 요청을 만들 수 있다', () async {
    late TransferAttempt prepared;
    final methods = <String>[];
    var posts = 0;
    final api = isolatedApi((r) {
      methods.add(r.method);
      if (r.method == 'GET') {
        expect(r.url.path, '/api/customer/transfers/${prepared.requestNo}');
        return transferJson(
            readReceipt(prepared.original!, posts == 1 ? '처리중' : '거절'));
      }
      final body = jsonDecode(r.body) as Map<String, dynamic>;
      expect(body.remove('accountPassword'), '1234');
      expect(body, jsonDecode(prepared.original!.jsonBody));
      if (++posts == 1) {
        return transferJson({'code': 'FDS_PENDING', 'message': 'fixture'}, 503);
      }
      return transferJson(
          {'code': 'DEPOSIT_NOT_APPROVED', 'message': 'fixture'}, 403);
    });
    prepared = await api.prepare(
        accountId: 123,
        requestType: '입금',
        amount: '1000000',
        depositReference: 'first-reference');
    final pending = await api.submit(prepared, accountPassword: '1234');
    expect(pending.isFinal, isFalse);
    expect(pending.code, 'FDS_PENDING');

    final results = await Future.wait([
      api.recover(prepared.requestNo, accountId: 123, accountPassword: '1234'),
      api.recover(prepared.requestNo, accountId: 123, accountPassword: '1234'),
    ]).timeout(const Duration(seconds: 5));
    expect(methods, ['POST', 'GET', 'POST', 'GET']);
    for (final result in results) {
      expect(result.isFinal, isTrue);
      expect(result.status, '거절');
      expect(result.code, 'DEPOSIT_NOT_APPROVED');
      expect(result.receipt?.processedAt, isNotNull);
      expect(result.receipt?.resultTxNo, isNull);
    }
    final next = await api.prepare(
        accountId: 123,
        requestType: '입금',
        amount: '1000000',
        depositReference: 'second-reference');
    expect(next.requestNo, isNot(prepared.requestNo));
  });
  test(
      'malformed success cannot turn an unknown transaction into completed/rejected',
      () async {
    for (final wrong in ['requestNo', 'resultTxNo', 'processedAt', 'status']) {
      final api = isolatedApi((r) {
        final no = jsonDecode(r.body)['requestNo'] as String;
        final row = receiptJson(no, '완료');
        row[wrong] = wrong == 'requestNo'
            ? 'RQ-other'
            : wrong == 'status'
                ? 'unknown'
                : null;
        return transferJson(row);
      });
      final row = await api.submit(await withdrawal(api), accountPassword: '1234');
      expect(row.isFinal, isFalse);
      expect(row.issue, TransferIssue.uncertain);
    }
  });
  test(
      'recovery and lookup share request lock; concurrent recovery posts only once',
      () async {
    late TransferAttempt prepared;
    var posts = 0;
    final gate = Completer<http.Response>();
    final api = isolatedApi((r) {
      if (r.method == 'GET')
        return transferJson(readReceipt(prepared.original!));
      if (++posts == 1)
        return transferJson(
            {'code': 'RESULT_UNCONFIRMED', 'message': 'fixture'}, 503);
      return gate.future;
    });
    prepared = await withdrawal(api);
    await api.submit(prepared, accountPassword: '1234');
    final first = api.recover(prepared.requestNo, accountId: 123);
    final duplicate = api.recover(prepared.requestNo, accountId: 123);
    await Future<void>.delayed(Duration.zero);
    expect(posts, 2);
    gate.complete(transferJson(receiptJson(prepared.requestNo, '완료')));
    await Future.wait([first, duplicate]);
    expect(posts, 2);
  });
  for (final fail in [false, true]) {
    test(
        'confirmed result stays complete when query refresh ${fail ? 'fails' : 'succeeds'}',
        () async {
      final queries = RefreshQueries(fail: fail);
      final api = isolatedApi(
          (r) =>
              transferJson(receiptJson(jsonDecode(r.body)['requestNo'], '완료')),
          queries: queries);
      final prepared = await withdrawal(api);
      final completed = await api.submit(prepared, accountPassword: '1234');
      final view = await api.refreshCompleted(completed, pendingDeal(prepared));
      expect(view.status, '완료');
      expect(view.txNo, 'TX-fixture');
      expect(view.createdAt, DateTime(2026, 12, 1, 9));
      expect(view.processedAt, DateTime(2026, 12, 1, 9, 0, 2));
      expect(
          queries.reads, ['balance:123', 'history:123', 'detail:TX-fixture']);
      expect(
          view.after, fail ? null : 999); // 최신 사본 900원을 이 거래의 after로 사용하지 않는다.
      expect(view.queryWarning.isNotEmpty, fail);
    });
  }
  for (final code in ['REQUEST_CONFLICT', 'LEDGER_COPY_MISMATCH']) {
    test(
        '$code requires investigation; a later processing GET does not unlock POST',
        () async {
      late TransferAttempt prepared;
      var posts = 0;
      final api = isolatedApi((r) {
        if (r.method == 'GET')
          return transferJson(readReceipt(prepared.original!));
        posts++;
        return transferJson({'code': code, 'message': 'investigation'}, 503);
      });
      prepared = await withdrawal(api);
      await api.submit(prepared, accountPassword: '1234');
      final result = await api.recover(prepared.requestNo, accountId: 123);
      expect(result.recoveryBlocked, isTrue);
      expect(posts, 1);
    });
  }
  test(
      'missing original after real process loss supports GET only, never reconstructs approval/body',
      () async {
    var posts = 0;
    final original = TransferOriginal(
        requestNo: 'RQ-server-only',
        accountId: 123,
        requestType: '출금',
        amount: '100');
    final api = isolatedApi((r) {
      if (r.method == 'POST') posts++;
      return transferJson(readReceipt(original));
    });
    final observed = await api.lookup(original.requestNo, accountId: 123);
    expect(observed.original, isNull);
    expect(observed.status, '처리중');
    await expectLater(
        api.recover(original.requestNo, accountId: 123),
        throwsA(
            isA<ApiError>().having((e) => e.code, 'code', 'MISSING_ORIGINAL')));
    expect(posts, 0);
  });
  test('GET 404 or repository outage is a query error, never a recovery POST',
      () async {
    for (final code in [
      'RESOURCE_NOT_FOUND',
      'TRANSFER_STORE_NOT_READY',
      'INTERNAL_SERVER_ERROR'
    ]) {
      var posts = 0;
      final api = isolatedApi((r) {
        if (r.method == 'POST') {
          posts++;
          return transferJson(
              {'code': 'RESULT_UNCONFIRMED', 'message': 'fixture'}, 503);
        }
        return transferJson({'code': code, 'message': 'lookup failed'}, 404);
      });
      final prepared = await withdrawal(api);
      await api.submit(prepared, accountPassword: '1234');
      final result = await api.recover(prepared.requestNo, accountId: 123);
      expect(result.issue, TransferIssue.queryFailed);
      expect(posts, 1);
      expect(result.isFinal, isFalse);
    }
  });
  test('mismatching GET original blocks recovery', () async {
    late TransferAttempt prepared;
    var posts = 0;
    final api = isolatedApi((r) {
      if (r.method == 'POST') {
        posts++;
        return transferJson(
            {'code': 'RESULT_UNCONFIRMED', 'message': 'fixture'}, 503);
      }
      return transferJson({...readReceipt(prepared.original!), 'amount': 101});
    });
    prepared = await withdrawal(api);
    await api.submit(prepared, accountPassword: '1234');
    final result = await api.recover(prepared.requestNo, accountId: 123);
    expect(result.issue, TransferIssue.conflict);
    expect(result.recoveryBlocked, isTrue);
    expect(posts, 1);
  });
  test(
      'JWT expiration retains original, reauthentication must be the same customer',
      () async {
    var expired = true;
    late TransferAttempt prepared;
    final store = MemoryTransferRecoveryStore();
    final api = isolatedApi((r) {
      if (expired)
        return transferJson(
            {'code': 'UNAUTHORIZED', 'message': 'expired'}, 401);
      return transferJson(r.method == 'GET'
          ? readReceipt(prepared.original!)
          : receiptJson(prepared.requestNo, '완료'));
    }, store: store);
    prepared = await withdrawal(api);
    await expectLater(api.submit(prepared, accountPassword: '1234'), throwsA(isA<ApiError>()));
    expect(Session.accessToken, '');
    expect((await store.read(prepared.owner, prepared.requestNo))!.issue,
        TransferIssue.authentication);
    Session.accessToken = testCustomerToken(8);
    await expectLater(api.stored(prepared.requestNo), throwsA(isA<ApiError>()));
    await expectLater(api.recover(prepared.requestNo, accountId: 123),
        throwsA(isA<ApiError>()));
    expect(await api.pending(), isEmpty);
    Session.accessToken = testCustomerToken();
    expired = false;
    final restored = await api.recover(prepared.requestNo, accountId: 123);
    expect(restored.original!.jsonBody, prepared.original!.jsonBody);
    expect(restored.status, '완료');
  });
  test(
      'late response after member switch is hidden and never overwrites a new member transaction',
      () async {
    final delayed = Completer<http.Response>();
    final api = isolatedApi((_) => delayed.future);
    final prepared = await withdrawal(api);
    final sending = api.submit(prepared, accountPassword: '1234');
    await Future<void>.delayed(Duration.zero);
    Session.accessToken = testCustomerToken(8);
    delayed.complete(transferJson(receiptJson(prepared.requestNo, '완료')));
    await expectLater(sending, throwsA(isA<ApiError>()));
    expect(await api.pending(), isEmpty);
    Session.accessToken = testCustomerToken();
    expect((await api.stored(prepared.requestNo))!.isFinal, isFalse);
  });
  test(
      'same-member reauthentication while loading original cannot start a deferred POST',
      () async {
    var posts = 0;
    final store = PausedReadStore();
    final api = isolatedApi((_) {
      posts++;
      return transferJson({});
    }, store: store);
    final prepared = await withdrawal(api);
    store.paused = true;
    final sending = api.submit(prepared, accountPassword: '1234');
    await Future<void>.delayed(Duration.zero);
    Session.clear();
    Session.accessToken = testCustomerToken();
    store.gate.complete();
    await expectLater(sending, throwsA(isA<ApiError>()));
    expect(posts, 0);
  });
  test('network timeout cannot create a new request or a confirmed rejection',
      () async {
    final api = isolatedApi((_) => throw TimeoutException('fixture timeout'));
    final prepared = await withdrawal(api);
    final timedOut = await api.submit(prepared, accountPassword: '1234');
    expect(timedOut.code, 'NO_ANSWER');
    expect(timedOut.isFinal, isFalse);
    expect((await withdrawal(api)).requestNo, prepared.requestNo);
  });
  test(
      'controller recreation and same-member logout/login reuse memory original; full app restart does not',
      () async {
    final store = MemoryTransferRecoveryStore();
    final api = isolatedApi((_) => throw StateError('no HTTP'), store: store);
    final original = await withdrawal(api);
    Session.clear();
    Session.accessToken = testCustomerToken();
    final recreated =
        isolatedApi((_) => throw StateError('no HTTP'), store: store);
    expect((await withdrawal(recreated)).requestNo, original.requestNo);
    final restarted = isolatedApi((_) => throw StateError('no HTTP'));
    expect(await restarted.stored(original.requestNo), isNull);
    expect(store.securePersistenceAvailable, isFalse);
  });
  test('store failure before first HTTP blocks transmission', () async {
    for (final failAt in [1, 2]) {
      var posts = 0;
      final api = isolatedApi((_) {
        posts++;
        return transferJson({});
      }, store: FailingStore(failAt));
      if (failAt == 1) {
        await expectLater(withdrawal(api), throwsA(isA<ApiError>()));
      } else {
        final prepared = await withdrawal(api);
        await expectLater(api.submit(prepared, accountPassword: '1234'), throwsA(isA<ApiError>()));
      }
      expect(posts, 0);
    }
  });
  test(
      'normal app path cannot POST or invoke Sample with a real server account',
      () async {
    var calls = 0;
    final api = TransferApi(
        connection: Client(
            url: 'http://127.0.0.1:19402',
            transport: MockClient((_) async {
              calls++;
              return transferJson({});
            })),
        store: MemoryTransferRecoveryStore());
    final prepared = await withdrawal(api);
    expect(api.writesAllowed, isFalse);
    await expectLater(api.submit(prepared, accountPassword: '1234'),
        throwsA(isA<ApiError>().having((e) => e.code, 'code', 'READ_ONLY')));
    await expectLater(api.recover(prepared.requestNo, accountId: 123),
        throwsA(isA<ApiError>()));
    final account = Account(
        id: 123, no: '110-123', name: '계좌', balance: null, readOnly: true);
    await expectLater(api.send(account: account, type: '출금', amount: 1),
        throwsA(isA<ApiError>()));
    if (serverReads) {
      final example =
          Account(id: 1, no: 'example-only', name: '예시', balance: 100);
      await expectLater(api.send(account: example, type: '입금', amount: 1),
          throwsA(isA<ApiError>()));
      expect(example.balance, 100);
    }
    expect(account.balance, isNull);
    expect(calls, 0);
  });
  test(
      'a result-store failure retains original and does not resend an already completed debit',
      () async {
    final store = FailingStore(3);
    var posts = 0;
    late TransferAttempt prepared;
    final api = isolatedApi((r) {
      if (r.method == 'GET')
        return transferJson(readReceipt(prepared.original!, '완료'));
      posts++;
      return transferJson(receiptJson(prepared.requestNo, '완료'));
    }, store: store);
    prepared = await withdrawal(api);
    await expectLater(api.submit(prepared, accountPassword: '1234'), throwsA(isA<ApiError>()));
    expect((await api.stored(prepared.requestNo))!.attempted, isTrue);
    expect(
        (await api.recover(prepared.requestNo, accountId: 123)).status, '완료');
    expect(posts, 1);
  });
  test(
      'two controllers sharing recovery memory cannot transmit the same original concurrently',
      () async {
    final store = MemoryTransferRecoveryStore();
    final gate = Completer<http.Response>();
    var posts = 0;
    Future<http.Response> handler(http.Request r) async {
      posts++;
      return gate.future;
    }

    final first = isolatedApi(handler, store: store);
    final second = isolatedApi(handler, store: store);
    final prepared = await withdrawal(first);
    final one = first.submit(prepared, accountPassword: '1234');
    final two = second.submit(prepared, accountPassword: '1234');
    await Future<void>.delayed(Duration.zero);
    expect(posts, 1);
    gate.complete(transferJson(receiptJson(prepared.requestNo)));
    await Future.wait([one, two]);
  });
  test('isolated transport rejects development default and remote URLs', () {
    for (final url in [
      'http://127.0.0.1:8080',
      'https://production.invalid',
      'http://10.0.2.2:8080'
    ]) {
      expect(
          () => TransferApi.isolated(
              connection: Client(url: url),
              store: MemoryTransferRecoveryStore()),
          throwsArgumentError);
    }
  });
  test(
      'staff, unsigned display name and missing JWT cannot access recovery data',
      () async {
    final api = isolatedApi((_) => throw StateError('no HTTP'));
    for (final token in ['', 'example', testCustomerToken(7, 'STAFF')]) {
      Session.accessToken = token;
      Session.memberName = 'same display name';
      await expectLater(api.pending(), throwsA(isA<ApiError>()));
    }
  });
}
