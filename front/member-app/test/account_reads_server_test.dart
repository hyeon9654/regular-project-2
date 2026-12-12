// 기존 격리 PostgreSQL/mTLS 실행기에서만 환경변수를 전달한다.
// 고객 인증은 fixture JWT이며 실제 회원가입/로그인 검증과 구분한다.
import "dart:io";
import "package:fink_app/api/account_api.dart";
import "package:fink_app/api/client.dart";
import "package:fink_app/data/session.dart";
import "package:flutter_test/flutter_test.dart";

void main() {
  final url = Platform.environment["FINK_READ_FIXTURE_URL"];
  final token = Platform.environment["FINK_READ_FIXTURE_TOKEN"];
  test("isolated PostgreSQL and actual mTLS: Flutter read adapter", () async {
    final uri = Uri.parse(url!);
    expect(uri.host, "127.0.0.1");
    expect(uri.scheme, "http");
    final previousOverrides = HttpOverrides.current;
    HttpOverrides.global = null;
    final connection = Client(url: url);
    addTearDown(() {
      connection.transport.close();
      Session.clear();
      HttpOverrides.global = previousOverrides;
    });
    Session.accessToken = token!;
    final api = AccountApi(useServer: true, connection: connection);
    final accounts = await api.readAccounts();
    expect(accounts.length, greaterThan(1));
    expect(accounts.every((a) => a.readOnly && a.balance == null), isTrue);
    await api.readBalances(accounts);
    final first = accounts.singleWhere((a) => a.id == 1);
    expect(first.balance, isNotNull);
    expect(first.copyBalance!.source, "DB1_COPY");
    final fresh = accounts.where((a) => a.balanceState == "사본 없음");
    expect(fresh, isNotEmpty);
    expect(fresh.every((a) => a.balance == null), isTrue);

    final rows = await api.readDeals(first, "전체", 0, 5);
    expect(rows, isNotEmpty);
    final completed = rows.firstWhere((d) => d.status == "완료" && d.txNo.isNotEmpty);
    final detail = await api.readDetail(completed);
    expect(detail.txNo, completed.txNo);
    expect(detail.accountId, first.id);
    expect(detail.amount, completed.amount);
    expect(detail.after, completed.after);
    final withdrawals = await api.readDeals(first, "출금", 0, 5);
    expect(withdrawals.every((d) => d.type == "출금" && d.amount < 0), isTrue);
    await api.readDeals(first, "전체", 1, 5);
    Session.accessToken = "invalid-fixture";
    await expectLater(api.readAccounts(), throwsA(isA<ApiError>().having((e) => e.code, "code", "UNAUTHORIZED")));
  }, skip: url == null || token == null ? "격리 서버 실행기가 제공한 URL/JWT가 필요합니다" : false);
}
