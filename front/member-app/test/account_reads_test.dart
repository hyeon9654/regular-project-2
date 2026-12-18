import "dart:async";
import "dart:convert";
import "package:fink_app/api/account_api.dart";
import "package:fink_app/api/client.dart";
import "package:fink_app/api/read_mapping.dart";
import "package:fink_app/api/transfer_api.dart";
import "package:fink_app/data/models.dart";
import "package:fink_app/data/session.dart";
import "package:flutter_test/flutter_test.dart";
import "package:http/http.dart" as http;
import "package:http/testing.dart";

http.Response jsonResponse(Object? body, [int code = 200]) =>
    http.Response(jsonEncode(body), code, headers: {"content-type": "application/json; charset=utf-8"});
Account remoteAccount([int id = 123]) => Account(id: id, no: "110-$id", name: "계좌", balance: null, readOnly: true);
Map<String, Object?> copyJson({int balance = 0, int account = 123}) => {
  "accountId": account, "entryId": 9, "balanceAfter": balance, "txNo": "TX-original",
  "occurredAt": "2026-11-01T00:10:20", "copiedAt": "2026-11-02T00:00:05", "source": "DB1_COPY",
};
Map<String, Object?> historyJson({String status = "완료", String? request = "RQ-original", String? tx = "TX-original", int amount = -200, int? after = 0}) => {
  "accountNo": "110-123", "type": "출금", "name": "출금", "otherNo": null,
  "amount": amount, "after": after, "status": status, "txNo": tx, "requestNo": request,
  "at": "2026-11-01T00:10:20", "reason": null,
};
AccountApi mockApi(FutureOr<http.Response> Function(http.Request) handler) =>
    AccountApi(useServer: true, connection: Client(url: "http://fixture.invalid", transport: MockClient((request) async => await handler(request))));

void main() {
  tearDown(Session.clear);
  for (final count in [0, 1, 3]) {
    test("DB2 account list $count: ID, display number, unknown balance", () async {
      final api = mockApi((request) {
        expect(request.method, "GET");
        expect(request.url.path, "/api/customer/accounts");
        return jsonResponse(List.generate(count, (i) => {"accountId": i + 123, "accountNo": "110-${i + 123}"}));
      });
      final accounts = await api.readAccounts();
      expect(accounts.length, count);
      for (var i = 0; i < count; i++) {
        expect(accounts[i].id, i + 123);
        expect(accounts[i].no, "110-${i + 123}");
        expect(accounts[i].name, "계좌"); // 일반 라벨이며 상품명이 아니다.
        expect(accounts[i].balance, isNull);
        expect(accounts[i].readOnly, isTrue);
        expect(accounts[i].freezeStatus, "미확인");
      }
    });
  }
  test("계좌별 원장 동결 상태와 미확인 상태를 구분한다", () async {
    final api = mockApi((_) => jsonResponse([
      {"accountId": 1, "accountNo": "110-1", "frozen": true},
      {"accountId": 2, "accountNo": "110-2", "frozen": false},
      {"accountId": 3, "accountNo": "110-3", "frozen": null},
    ]));
    final accounts = await api.readAccounts();
    expect(accounts.map((account) => account.freezeStatus), ["동결", "정상", "미확인"]);
  });
  test("zero is a recorded copy, with original and copy timestamps", () async {
    final account = remoteAccount();
    final api = mockApi((request) {
      expect(request.url.path, endsWith("/accounts/123/balance/copy"));
      return jsonResponse(copyJson());
    });
    await api.readBalance(account);
    expect(account.balance, 0);
    expect(account.copyBalance!.entryId, 9);
    expect(account.copyBalance!.txNo, "TX-original");
    expect(account.copyBalance!.source, "DB1_COPY");
    expect(api.balanceAt(account), DateTime(2026, 11, 1, 0, 10, 20));
    expect(account.copyNotice, contains("2026-11-02"));
    expect(account.copyNotice, contains("출금 가능"));
  });
  for (final code in ["RESOURCE_NOT_FOUND", "LEDGER_COPY_NOT_FOUND", "BALANCE_COPY_UNAVAILABLE"]) {
    test("$code never becomes zero without confirmation from the ledger", () async {
      final paths = <String>[];
      final api = mockApi((r) {
        paths.add(r.url.path);
        if (r.url.path.endsWith("/balance")) {
          return jsonResponse({"code": "RESOURCE_NOT_FOUND", "message": "not owned"}, 404);
        }
        return jsonResponse({"code": code, "message": "fixture"}, code == "BALANCE_COPY_UNAVAILABLE" ? 503 : 404);
      });
      final account = remoteAccount();
      await api.readBalance(account);
      expect(account.balance, isNull);
      expect(account.copyBalance, isNull);
      expect(api.balanceAt(account), isNull);
      expect(account.balanceState, code == "BALANCE_COPY_UNAVAILABLE" ? "조회 실패" : "계좌 없음");
      expect(paths, ["/api/customer/transfers/accounts/123/balance/copy",
        if (code != "BALANCE_COPY_UNAVAILABLE") "/api/customer/transfers/accounts/123/balance"]);
    });
  }
  test("new account without a DB1 projection shows zero and an empty DB2 history", () async {
    final account = remoteAccount();
    final api = mockApi((request) {
      final path = request.url.path;
      if (path.endsWith("/entries")) return jsonResponse([]);
      if (path.endsWith("/balance")) {
        return jsonResponse({"accountId": 123, "entryId": null, "balanceAfter": 0, "txNo": null, "occurredAt": null});
      }
      return jsonResponse({"code": "RESOURCE_NOT_FOUND", "message": "no copy"}, 404);
    });
    await api.readBalance(account);
    expect(account.balance, 0);
    expect(account.copyNotice, contains("DB1 사본 없음"));
    expect(account.copyBalance, isNull);
    expect(await api.readDeals(account, "전체", 0, 5), isEmpty);
  });
  test("history reads the DB2 entries when DB1 lacks the account", () async {
    final account = remoteAccount();
    final api = mockApi((request) {
      if (request.url.path.endsWith("/history")) {
        return jsonResponse({"code": "RESOURCE_NOT_FOUND", "message": "no copy"}, 404);
      }
      expect(request.url.path, endsWith("/entries"));
      return jsonResponse([
        {"entryId": 9, "accountId": 123, "entryType": "출금", "amount": -200,
          "balanceAfter": 800, "txNo": "TX-original", "occurredAt": "2026-12-01T10:00:00"},
      ]);
    });
    final row = (await api.readDeals(account, "출금", 0, 5)).single;
    expect(row.amount, -200);
    expect(row.after, 800);
    expect(row.txNo, "TX-original");
    expect(await api.readDetail(row), same(row));
  });
  test("failed refresh clears old amount and time", () async {
    var calls = 0;
    final api = mockApi((r) => ++calls == 1 ? jsonResponse(copyJson(balance: 700)) : throw http.ClientException("offline"));
    final account = remoteAccount();
    await api.readBalance(account);
    expect(account.balance, 700);
    await api.readBalance(account);
    expect(account.balance, isNull);
    expect(account.balanceState, "조회 실패");
    expect(api.balanceAt(account), isNull);
  });
  test("copy account and source must match", () async {
    for (final row in [copyJson(account: 999), {...copyJson(), "source": "DB2"}]) {
      final account = remoteAccount();
      await mockApi((_) => jsonResponse(row)).readBalance(account);
      expect(account.balanceState, "조회 실패");
      expect(account.balance, isNull);
    }
  });
  test("filter, pagination, signed amount, null fields", () async {
    final api = mockApi((r) {
      expect(r.url.path, "/api/customer/transfers/accounts/123/history");
      expect(r.url.queryParameters, {"type": "출금", "page": "2", "size": "5"});
      return jsonResponse([historyJson(after: null, request: null)]);
    });
    final deal = (await api.readDeals(remoteAccount(), "출금", 2, 5)).single;
    expect(deal.amount, -200);
    expect(deal.after, isNull);
    expect(deal.afterText, "-");
    expect(deal.requestNo, "");
    expect(deal.otherNo, "");
    expect(deal.reason, "");
    expect(deal.at, DateTime(2026, 11, 1, 0, 10, 20));
  });
  test("incoming completed detail without requestNo uses transaction number", () async {
    final original = dealFromApi(historyJson(request: null), 123);
    final api = mockApi((r) {
      expect(r.url.path, "/api/customer/transfers/accounts/123/history/entries/TX-original");
      return jsonResponse({...historyJson(request: null, amount: 200), "type": "이체입금", "otherNo": "110-sender"});
    });
    final result = await api.readDetail(original);
    expect(result.type, "이체입금");
    expect(result.requestNo, "");
    expect(result.accountId, 123);
    expect(result.copy(status: "완료").accountId, 123);
  });
  test("history and detail reject a mismatched account or transaction", () async {
    await expectLater(mockApi((_) => jsonResponse([{...historyJson(), "accountNo": "110-someone-else"}]))
        .readDeals(remoteAccount(), "전체", 0, 5), throwsA(isA<ApiError>()));
    final original = dealFromApi(historyJson(), 123);
    for (final response in [historyJson(tx: "TX-wrong"), historyJson(status: "처리중")]) {
      await expectLater(mockApi((_) => jsonResponse(response)).readDetail(original), throwsA(isA<ApiError>()));
    }
    await expectLater(mockApi((_) => throw StateError("must not use requestNo as txNo"))
        .readDetail(dealFromApi(historyJson(tx: null), 123)), throwsA(isA<ApiError>()));
  });
  for (final status in ["처리중", "거절"]) {
    test("$status uses current request row; never treats requestNo as txNo", () async {
      final original = dealFromApi(historyJson(status: status, tx: null, after: null), 123);
      final result = await mockApi((_) => throw StateError("must not call entry API")).readDetail(original);
      expect(identical(result, original), isTrue);
      expect(result.status, status);
      expect(result.txNo, "");
      expect(result.requestNo, "RQ-original");
    });
  }
  test("JWT forwarded, missing/expired JWT clears session on 401", () async {
    for (final token in ["", "expired-fixture"]) {
      Session.accessToken = token;
      var expired = false;
      final connection = Client(url: "http://fixture.invalid", transport: MockClient((r) async {
        expect(r.headers["Authorization"], token.isEmpty ? null : "Bearer $token");
        return jsonResponse({"code": "UNAUTHORIZED", "message": "expired"}, 401);
      }))..onTimeOver = () { expired = true; };
      await expectLater(AccountApi(useServer: true, connection: connection).readAccounts(), throwsA(isA<ApiError>().having((e) => e.code, "code", "UNAUTHORIZED")));
      expect(expired, isTrue);
      expect(Session.accessToken, "");
    }
  });
  test("server failure and malformed success are errors, never empty list", () async {
    for (final response in [jsonResponse({"code": "LEDGER_DOWN", "message": "offline"}, 503), http.Response("not-json", 200), jsonResponse({})]) {
      await expectLater(mockApi((_) => response).readAccounts(), throwsA(isA<ApiError>()));
    }
  });
  test("stale balance success and error cannot replace latest response", () async {
    for (final stale in [jsonResponse(copyJson(balance: 100)), jsonResponse({"code": "BALANCE_COPY_UNAVAILABLE", "message": "old error"}, 503)]) {
      final delayed = Completer<http.Response>();
      var calls = 0;
      final api = mockApi((_) => ++calls == 1 ? delayed.future : jsonResponse(copyJson(balance: 900)));
      final account = remoteAccount();
      final first = api.readBalance(account);
      await api.readBalance(account);
      delayed.complete(stale);
      await first;
      expect(account.balance, 900);
      expect(account.balanceError, "");
    }
  });
  test("Web unsafe amounts rejected rather than rounded; native integer preserved", () {
    expect(() => apiInt(999999999999999999, web: true), throwsA(isA<ApiError>()));
    expect(apiInt(999999999999999999, web: false), 999999999999999999);
    expect(apiInt(100.0), 100);
    expect(() => apiInt(100.25), throwsA(isA<ApiError>()));
  });
  test("server account cannot enter example transfer or password approval", () async {
    final account = remoteAccount();
    await expectLater(transferApi.send(account: account, type: "입금", amount: 1), throwsA(isA<ApiError>().having((e) => e.code, "code", "READ_ONLY")));
    await expectLater(accountApi.checkPassword(account, "2580"), throwsA(isA<ApiError>()));
    expect(account.balance, isNull);
  });
}
