// Explicit disposable Streams launcher only. JWT identity/FDS approval are fixtures.
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/session.dart';

class LoseStreamsReply extends http.BaseClient {
  final delegate = http.Client();
  bool lose = false;
  int posts = 0;
  @override
  Future<http.StreamedResponse> send(http.BaseRequest request) async {
    if (request.method == 'POST') posts++;
    final response = await delegate.send(request);
    if (lose && request.method == 'POST') {
      lose = false;
      await response.stream.drain<void>();
      throw http.ClientException('isolated response discarded');
    }
    return response;
  }
  @override
  void close() => delegate.close();
}

void main() {
  final env = Platform.environment;
  group('actual HTTP/JWT to Redis Streams and PostgreSQL', () {
    late Client connection;
    late AccountApi queries;
    late TransferApi api;
    late LoseStreamsReply transport;
    HttpOverrides? previous;
    setUp(() {
      previous = HttpOverrides.current;
      HttpOverrides.global = null;
      Session.accessToken = env['FINK_STREAMS_TOKEN']!;
      transport = LoseStreamsReply();
      connection = Client(url: env['FINK_STREAMS_URL']!, transport: transport);
      queries = AccountApi(useServer: true, connection: connection);
      api = TransferApi.isolated(connection: connection,
          store: MemoryTransferRecoveryStore(), queries: queries);
    });
    tearDown(() {
      transport.close();
      Session.clear();
      HttpOverrides.global = previous;
    });
    test('original accounts, frozen, copy balance and signed history', () async {
      final accounts = await queries.readAccounts();
      expect(accounts.map((a) => a.id), containsAll([1, 4]));
      final account = accounts.singleWhere((a) => a.id == 1);
      await queries.readBalance(account);
      expect(account.copyBalance!.source, 'DB1_COPY');
      final rows = await queries.readDeals(account, '출금', 0, 10);
      expect(rows, isNotEmpty);
      expect(rows.every((row) => row.amount < 0), isTrue);
      final detail = await queries.readDetail(rows.first);
      expect(detail.txNo, rows.first.txNo);
    });
    test('wrong password preserves original; retry and confirmed recovery', () async {
      final prepared = await api.prepare(accountId: 1, requestType: '출금', amount: '1');
      final wrong = await api.submit(prepared, accountPassword: '9999');
      expect(wrong.code, 'ACCOUNT_PASSWORD_MISMATCH');
      expect(wrong.passwordRequired, isTrue);
      final done = await api.recover(prepared.requestNo, accountId: 1, accountPassword: '1234');
      expect(done.status, '완료');
      expect(done.requestNo, prepared.requestNo);
      expect((await api.recover(prepared.requestNo, accountId: 1)).status, '완료');
    });
    test('discarded real response recovers without another financial POST', () async {
      final prepared = await api.prepare(accountId: 1, requestType: '출금', amount: '1');
      transport.lose = true;
      final unknown = await api.submit(prepared, accountPassword: '1234');
      expect(unknown.status, '처리중');
      final recovered = await api.recover(prepared.requestNo, accountId: 1);
      expect(recovered.status, '완료');
      expect(transport.posts, 1);
    });
  }, skip: env['FINK_STREAMS_URL'] == null ? 'Requires the disposable --streams launcher' : false);
}
