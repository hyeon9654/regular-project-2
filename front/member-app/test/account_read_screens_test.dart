import "package:fink_app/api/account_api.dart";
import "package:http/http.dart" as http;
import "dart:async";
import "package:fink_app/common/parts.dart";
import "package:fink_app/common/ui.dart";
import "package:fink_app/data/models.dart";
import "package:fink_app/data/sample.dart";
import "package:fink_app/data/session.dart";
import "package:fink_app/screens/home/home.dart";
import "package:fink_app/screens/home/account_detail.dart";
import "package:fink_app/screens/home/deal_list.dart";
import "package:fink_app/screens/home/deal_detail.dart";
import "package:fink_app/screens/money/deposit_amount.dart";
import "package:fink_app/screens/money/withdraw_amount.dart";
import "package:fink_app/screens/transfer/transfer_from.dart";
import "package:flutter_test/flutter_test.dart";
import "fake_bank.dart";
import "account_reads_test.dart" show mockApi, jsonResponse, copyJson, historyJson, remoteAccount;
import "widget_test.dart" show loadFont, word;

Future<void> showScreen(WidgetTester tester, Widget screen) async {
  tester.view.devicePixelRatio = 1;
  tester.view.physicalSize = const Size(360, 844);
  addTearDown(tester.view.reset);
  await tester.pumpWidget(MaterialApp(theme: ThemeData(fontFamily: "IBM Plex Sans KR"), home: screen));
  await tester.pumpAndSettle();
}

void main() {
  setUpAll(loadFont);
  setUp(() { Session.clear(); Sample.reset(); });

  testWidgets("M19 empty accounts differs from server outage", (tester) async {
    await showScreen(tester, HomeScreen(api: homeApi((_) => jsonResponse([]))));
    expect(find.text("계좌가 없습니다"), findsOneWidget);
    await tester.pumpWidget(const SizedBox());
    await showScreen(tester, HomeScreen(api: homeApi((_) => jsonResponse({"code": "LEDGER_DOWN", "message": "fixture server down"}, 503))));
    expect(find.text("계좌가 없습니다"), findsNothing);
    expect(word("fixture server down"), findsOneWidget);
  });

  testWidgets("M19 shows zero for a DB1 copy and a new DB2 account", (tester) async {
    final api = homeApi((r) {
      if (r.url.path == "/api/customer/accounts") return jsonResponse([
        {"accountId": 123, "accountNo": "110-123"}, {"accountId": 124, "accountNo": "110-124"},
      ]);
      if (r.url.path.endsWith("/123/balance/copy")) return jsonResponse(copyJson());
      if (r.url.path.endsWith("/124/balance/copy")) return jsonResponse({"code": "LEDGER_COPY_NOT_FOUND", "message": "copy not ready"}, 404);
      if (r.url.path.endsWith("/124/balance")) return jsonResponse({"accountId": 124, "balanceAfter": 0, "entryId": null});
      return jsonResponse([historyJson()]);
    });
    await showScreen(tester, HomeScreen(api: api));
    expect(find.text("0원"), findsNWidgets(2));
    expect(find.textContaining("2026-11-01"), findsWidgets);
    expect(find.textContaining("2026-11-02"), findsWidgets);
    expect(tester.takeException(), isNull);
  });

  testWidgets("M20 refresh loads both balance and recent history for selected ID", (tester) async {
    var balances = 0;
    var histories = 0;
    final api = homeApi((r) {
      expect(r.url.path, contains("/accounts/124/"));
      if (r.url.path.endsWith("balance/copy")) return jsonResponse(copyJson(account: 124, balance: ++balances * 10));
      histories++;
      return jsonResponse([]);
    });
    await showScreen(tester, AccountDetailScreen(account: remoteAccount(124), api: api));
    final dynamic state = tester.state(find.byType(AccountDetailScreen));
    await state.load();
    await tester.pumpAndSettle();
    expect(balances, 2);
    expect(histories, 2);
    expect(find.text("20원"), findsOneWidget);
    expect(find.text("미확인"), findsOneWidget); // 동결 여부 미제공을 정상으로 단정하지 않는다.
    expect(tester.takeException(), isNull);
  });

  for (final oldError in [false, true]) {
    testWidgets("M21 filter race ignores stale ${oldError ? 'error' : 'success'}", (tester) async {
      final slow = Completer<dynamic>();
      final api = homeApi((r) async {
        if (r.url.path.endsWith("balance/copy")) return jsonResponse(copyJson());
        final type = r.url.queryParameters["type"];
        if (type == "입금") return await slow.future;
        if (r.url.queryParameters["page"] != "0") return jsonResponse([]);
        return jsonResponse([{...historyJson(), "name": type == "출금" ? "latest withdrawal" : "initial"}]);
      });
      await showScreen(tester, DealListScreen(account: remoteAccount(), api: api));
      final dynamic state = tester.state(find.byType(DealListScreen));
      state.onType("입금");
      await tester.pump();
      state.onType("출금");
      await tester.pumpAndSettle();
      slow.complete(oldError ? jsonResponse({"code": "ERROR", "message": "stale error"}, 503) : jsonResponse([{...historyJson(), "name": "stale deposit"}]));
      await tester.pumpAndSettle();
      expect(find.text("latest withdrawal"), findsOneWidget);
      expect(find.text("stale deposit"), findsNothing);
      expect(word("stale error"), findsNothing);
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets("M21 more double click and filter change discard in-flight old page", (tester) async {
    final slow = Completer<dynamic>();
    var oldPageRequests = 0;
    var firstPageProbe = true;
    final api = homeApi((r) async {
      if (r.url.path.endsWith("balance/copy")) return jsonResponse(copyJson());
      final page = r.url.queryParameters["page"];
      final type = r.url.queryParameters["type"];
      if (type == "전체" && page == "1") {
        if (firstPageProbe) { firstPageProbe = false; return jsonResponse([historyJson()]); }
        oldPageRequests++;
        return await slow.future;
      }
      return jsonResponse(page == "0" ? [{...historyJson(), "name": type == "출금" ? "filtered row" : "page zero"}] : []);
    });
    await showScreen(tester, DealListScreen(account: remoteAccount(), api: api));
    final dynamic state = tester.state(find.byType(DealListScreen));
    final Future<void> first = state.onMore();
    await state.onMore();
    state.onType("출금");
    await tester.pumpAndSettle();
    slow.complete(jsonResponse([{...historyJson(), "name": "old page"}]));
    await first;
    await tester.pumpAndSettle();
    expect(oldPageRequests, 1);
    expect(find.text("filtered row"), findsOneWidget);
    expect(find.text("old page"), findsNothing);
  });

  testWidgets("M21 more appends next page once", (tester) async {
    final pages = <String>[];
    final api = homeApi((r) {
      if (r.url.path.endsWith("balance/copy")) return jsonResponse(copyJson());
      final page = r.url.queryParameters["page"]!;
      pages.add(page);
      return jsonResponse(page == "2" ? [] : [{...historyJson(), "name": "page-$page"}]);
    });
    await showScreen(tester, DealListScreen(account: remoteAccount(), api: api));
    final dynamic state = tester.state(find.byType(DealListScreen));
    await state.onMore();
    await tester.pumpAndSettle();
    expect(find.text("page-0"), findsOneWidget);
    expect(find.text("page-1"), findsOneWidget);
    expect(pages, ["0", "1", "1", "2"]);
  });

  testWidgets("M22 incoming transaction without request number fetches entry API", (tester) async {
    final account = remoteAccount();
    final api = homeApi((r) {
      if (r.url.path.endsWith("/history")) return jsonResponse([historyJson(request: null)]);
      expect(r.url.path, endsWith("/entries/TX-original"));
      return jsonResponse({...historyJson(request: null), "name": "actual detail"});
    });
    final row = (await api.readDeals(account, "전체", 0, 5)).single;
    await showScreen(tester, DealDetailScreen(deal: row, api: api));
    expect(find.text("거래번호"), findsOneWidget);
    expect(find.text("요청번호"), findsNothing);
    expect(find.textContaining("actual detail"), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  for (final status in ["처리중", "거절"]) {
    testWidgets("M22 $status remains a request, unknown balance and reason", (tester) async {
      final api = homeApi((_) => jsonResponse([historyJson(status: status, tx: null, after: null)]));
      final row = (await api.readDeals(remoteAccount(), "전체", 0, 5)).single;
      await showScreen(tester, DealDetailScreen(deal: row, api: api));
      expect(find.text("거래번호"), findsNothing);
      expect(find.text("요청번호"), findsOneWidget);
      expect(find.text("-"), findsOneWidget);
      expect(find.textContaining("재전송하지 않습니다"), findsOneWidget);
    });
  }

  for (final action in ["입금", "출금", "이체"]) {
    testWidgets("M20 $action keeps second selected account", (tester) async {
      await showScreen(tester, AccountDetailScreen(account: Sample.accounts[1], api: FakeBank().queries));
      final card = tester.widget<WalletCard>(find.byType(WalletCard));
      if (action == "입금") { card.onDeposit(); }
      if (action == "출금") { card.onWithdraw(); }
      if (action == "이체") { card.onTransfer(); }
      await tester.pumpAndSettle();
      if (action == "입금") {
        final dynamic state = tester.state(find.byType(DepositAmountScreen));
        expect((state.account as Account).id, Sample.accounts[1].id);
      } else if (action == "출금") {
        final dynamic state = tester.state(find.byType(WithdrawAmountScreen));
        expect((state.account as Account).id, Sample.accounts[1].id);
      } else {
        final dynamic state = tester.state(find.byType(TransferFromScreen));
        expect((state.account as Account).id, Sample.accounts[1].id);
      }
      expect(tester.takeException(), isNull);
    });
  }
}

AccountApi homeApi(FutureOr<http.Response> Function(http.Request) handler) => mockApi((r) => r.url.path == "/api/customer/me" ? jsonResponse({"name":"Fixture member"}) : handler(r));
