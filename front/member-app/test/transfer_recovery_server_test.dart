import 'dart:convert';
// 기존 disposable PostgreSQL 실행기에서만 실행한다. 실제 회원가입/로그인 검증은 아니다.
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';

class RecordingFixtureClient extends http.BaseClient {
  final http.Client delegate = http.Client();
  final List<String> bodies = [];
  @override
  Future<http.StreamedResponse> send(http.BaseRequest request) {
    if (request.method == 'POST' && request is http.Request)
      bodies.add(request.body);
    return delegate.send(request);
  }

  @override
  void close() => delegate.close();
}

void main() {
  final env = Platform.environment;
  final url = env['FINK_FRONT02_URL'];
  test(
      'isolated PostgreSQL: DB2 committed, DB1 copy failed, identical original repairs once',
      () async {
    final endpoint = Uri.parse(url!);
    expect(endpoint.host, '127.0.0.1');
    expect(endpoint.port, isNot(8080));
    final control = Uri.parse(env['FINK_FRONT02_RESTORE_URL']!);
    expect(control.host, '127.0.0.1');
    final previous = HttpOverrides.current;
    HttpOverrides.global = null;
    final transport = RecordingFixtureClient();
    addTearDown(() {
      transport.close();
      Session.clear();
      HttpOverrides.global = previous;
    });
    Session.accessToken = env['FINK_FRONT02_TOKEN']!;
    final connection = Client(url: url, transport: transport);
    final queries = AccountApi(useServer: true, connection: connection);
    final api = TransferApi.isolated(
        connection: connection,
        store: MemoryTransferRecoveryStore(),
        queries: queries);
    final prepared =
        await api.prepare(accountId: 1, requestType: '출금', amount: '1');
    final failed = await api.submit(prepared, accountPassword: '1234');
    expect(failed.code, 'RESULT_UNCONFIRMED');
    expect(failed.isFinal, isFalse);
    final observed = await api.lookup(prepared.requestNo, accountId: 1);
    expect(observed.receipt!.status, '처리중');
    expect(transport.bodies.length, 1); // GET은 재처리하지 않는다.
    final no = env['FINK_FRONT02_ACCOUNT_NO']!;
    final account =
        Account(id: 1, no: no, name: '계좌', balance: null, readOnly: true);
    await queries.readBalance(account);
    final live =
        await connection.get('/api/customer/transfers/accounts/1/balance');
    expect(account.balance, live['balanceAfter'] + 1); // 실제 차감과 지연된 사본을 구분한다.
    final restored = await http.post(control,
        headers: {'X-Fixture-Control': env['FINK_FRONT02_CONTROL_KEY']!});
    expect(restored.statusCode, 204);
    final recovered = await Future.wait([
      api.recover(prepared.requestNo, accountId: 1),
      api.recover(prepared.requestNo, accountId: 1),
    ]);
    expect(recovered.every((r) => r.status == '완료'), isTrue);
    expect(transport.bodies.length, 2);
    final firstBody = jsonDecode(transport.bodies[0]) as Map;
    firstBody.remove('accountPassword');
    expect(firstBody, jsonDecode(transport.bodies[1]));
    final context = Deal(
        accountId: 1,
        ownerId: '7',
        accountNo: no,
        type: '출금',
        name: '출금',
        amount: -1,
        status: '처리중',
        requestNo: prepared.requestNo,
        at: DateTime(2026, 12, 1));
    final result = await api.refreshCompleted(recovered.first, context);
    expect(result.status, '완료');
    expect(result.txNo, isNotEmpty);
    expect(result.after, live['balanceAfter']);
    expect(result.queryWarning, '');
    await api.recover(prepared.requestNo, accountId: 1);
    expect(transport.bodies.length, 2);
    // 운영 금융정보가 아닌 fixture 요청번호만 별도 SQL 검증용으로 출력한다.
    // ignore: avoid_print
    print('FRONT02_FIXTURE_REQUEST=${prepared.requestNo}');
  }, skip: url == null ? '기존 격리 서버 실행기가 제공한 환경이 필요합니다' : false);
}
