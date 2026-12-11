import "dart:convert";
import "package:flutter/foundation.dart";
import "package:flutter_test/flutter_test.dart";
import "package:http/http.dart" as http;
import "package:http/testing.dart";
import "package:fink_app/api/account_api.dart";
import "package:fink_app/api/client.dart";
import "package:fink_app/api/read_mapping.dart";

void main() {
  test("browser JSON with 18 digit money is rejected, never rounded for display", () async {
    final api = AccountApi(useServer: true, connection: Client(url: "http://fixture.invalid",
      transport: MockClient((r) async => http.Response(
        r.url.path == "/api/customer/accounts" ? '[{"accountId":123,"accountNo":"110-123"}]' :
        '{"accountId":123,"entryId":1,"balanceAfter":999999999999999999,"txNo":"TX-web",'
        '"occurredAt":"2026-11-01T00:00:00","copiedAt":"2026-11-02T00:00:00","source":"DB1_COPY"}', 200))));
    final account = (await api.readAccounts()).single;
    await api.readBalance(account);
    expect(account.balance, isNull);
    expect(account.balanceState, "조회 실패");
    expect(account.balanceError, matches(RegExp("정확|정밀")));
  }, skip: !kIsWeb ? "Chrome 실행으로 실제 Web JSON 정밀도를 검증합니다" : false);

  test("browser rejects unsafe account IDs; safe zero and signs survive", () {
    expect(() => apiInt(jsonDecode('999999999999999999')), throwsA(isA<ApiError>()));
    expect(apiInt(jsonDecode('0')), 0);
    expect(apiInt(jsonDecode('-12345')), -12345);
    expect(apiInt(jsonDecode('9007199254740991')), 9007199254740991);
  }, skip: !kIsWeb ? "Chrome 전용 정밀도 검증" : false);
}
