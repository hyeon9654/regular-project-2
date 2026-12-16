// Explicit disposable launcher only; real HTTP/JWT/mTLS/PG/Redis, fixture identity/FDS approvals.
import 'dart:convert';
import 'dart:async';
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/io_client.dart';
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/money/withdraw_amount.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'package:fink_app/screens/money/withdraw_result.dart';
import 'package:fink_app/screens/transfer/transfer_from.dart';
import 'package:fink_app/screens/transfer/transfer_to.dart';
import 'package:fink_app/screens/transfer/transfer_amount.dart';
import 'package:fink_app/screens/transfer/transfer_check.dart';
import 'package:fink_app/screens/transfer/transfer_result.dart';
import 'package:fink_app/screens/status/pending.dart';
import 'transfer_pending_test.dart' show openPending;
import 'widget_test.dart' show loadFont;

// Real I/O timers must not enter WidgetTester's fake clock. Requests and production adapters are unchanged.
class FixtureWidgetClient extends Client {
  final Zone ioZone=Zone.current;
  FixtureWidgetClient(String endpoint):super(url:endpoint,transport:IOClient(HttpClient()..idleTimeout=Duration.zero));
  Future<dynamic> io(Future<dynamic> Function() action) {
    final result=Completer<dynamic>();
    ioZone.run(() { action().then(result.complete,onError:(Object error,StackTrace stack){ result.completeError(error,stack); }); });
    return result.future;
  }
  @override Future<dynamic> get(String path) => io(()=>super.get(path));
  @override Future<dynamic> postJson(String path,String? body) => io(()=>super.postJson(path,body));
}

void main() {
  final env=Platform.environment;
  final enabled=env['FINK_AUTH_URL']!=null;
  setUpAll(loadFont);
  group('actual withdrawal/transfer screens on disposable mTLS servers', () {
    late Client connection;
    late AccountApi queries;
    late TransferApi api;
    HttpOverrides? previous;
    Future<void> control(String action) async {
      final response=await http.post(Uri.parse('${env['FINK_AUTH_CONTROL_URL']}/$action'),
        headers:{'X-Fixture-Control':env['FINK_AUTH_CONTROL_KEY']!});
      expect(response.statusCode,200);
    }
    Future<void> network(WidgetTester tester,Future<void> Function() action) async {
      await tester.runAsync(action); await tester.pumpAndSettle();
    }
    Future<void> loaded(WidgetTester tester,dynamic state) async {
      for(var i=0;i<100 && state.account==null;i++) {
        await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds:50)));
        await tester.pump(const Duration(milliseconds:50));
      }
      expect(state.account,isNotNull,reason:state.error);
    }
    Future<void> password(WidgetTester tester,String value) async {
      final dynamic state=tester.state(find.byType(PasswordCheckScreen));
      await network(tester,() async { state.pin=value; await state.onFull(); });
    }
    setUp(() async {
      previous=HttpOverrides.current; HttpOverrides.global=null;
      Session.accessToken=env['FINK_AUTH_TOKEN']!;
      connection=FixtureWidgetClient(env['FINK_AUTH_URL']!);
      queries=AccountApi(useServer:true,connection:connection);
      api=TransferApi.isolated(connection:connection,store:MemoryTransferRecoveryStore(),queries:queries);
      await control('unlock'); await control('lookup-reset');
    });
    tearDown(() { connection.transport.close(); Session.clear(); HttpOverrides.global=previous; });
    testWidgets('M27 wrong password -> same original reentry -> M28 and refreshed reads', (tester) async {
      await openPending(tester,WithdrawAmountScreen(queries:queries,api:api));
      final dynamic state=tester.state(find.byType(WithdrawAmountScreen));
      await loaded(tester,state); state.change(2);
      state.onSend(); await tester.pumpAndSettle();
      await password(tester,'9999');
      expect(find.byType(PasswordCheckScreen),findsOneWidget);
      final pending=(await api.pending()).single;
      expect(pending.code,'ACCOUNT_PASSWORD_MISMATCH'); expect(Session.customerId,'7');
      await password(tester,'1234');
      expect(find.byType(WithdrawDoneScreen),findsOneWidget);
      final stored=(await api.stored(pending.requestNo))!;
      expect(stored.status,'완료'); expect(stored.original!.jsonBody.contains('accountPassword'),false);
      expect(state.account.copyBalance,isNotNull);
      await network(tester,() async { expect((await queries.readDeals(state.account,'전체',0,10)).any((d)=>d.txNo==stored.receipt!.resultTxNo),true); });
    });
    testWidgets('M27 insufficient funds -> confirmed M29, never fake success', (tester) async {
      await openPending(tester,WithdrawAmountScreen(queries:queries,api:api));
      final dynamic state=tester.state(find.byType(WithdrawAmountScreen));
      await loaded(tester,state); state.change(900000);
      state.onSend(); await tester.pumpAndSettle(); await password(tester,'1234');
      expect(find.byType(WithdrawFailScreen),findsOneWidget);
      final deal=tester.widget<WithdrawFailScreen>(find.byType(WithdrawFailScreen)).deal;
      expect(deal.status,'거절'); expect(deal.reason,isNotEmpty); expect(deal.txNo,'');
    });
    testWidgets('M30-M34 actual recipient lookup and transfer; recent uses committed results', (tester) async {
      await openPending(tester,TransferFromScreen(queries:queries,api:api));
      final dynamic from=tester.state(find.byType(TransferFromScreen)); await loaded(tester,from);
      final account=from.account;
      await tester.tap(find.text('다음')); await tester.pumpAndSettle();
      final dynamic to=tester.state(find.byType(TransferToScreen));
      to.no.text=account.no; await to.onNext(); expect(to.error,contains('같은 계좌'));
      to.no.text='110-999999'; await network(tester,() async { await to.onNext(); });
      expect(to.error,contains('없는 계좌번호'));
      to.no.text='110-2000'; await network(tester,() async { await to.onNext(); });
      expect(find.byType(TransferAmountScreen),findsOneWidget);
      final amount=tester.widget<TransferAmountScreen>(find.byType(TransferAmountScreen));
      expect(amount.to.name,'f******8');
      final dynamic amountState=tester.state(find.byType(TransferAmountScreen)); amountState.change(2); await tester.pump();
      await tester.tap(find.text('다음')); await tester.pumpAndSettle();
      final dynamic check=tester.state(find.byType(TransferCheckScreen));
      check.onSend(); await tester.pumpAndSettle(); await password(tester,'1234');
      expect(find.byType(TransferDoneScreen),findsOneWidget);
      expect(account.copyBalance,isNotNull);
      await network(tester,() async { expect((await queries.readRecent()).first.no,'110-2000'); });
    });
    testWidgets('M33 transfer insufficient funds -> confirmed M35 with no ledger write', (tester) async {
      late dynamic account;
      late dynamic recipient;
      await network(tester,() async {
        account=(await queries.readAccounts()).first;
        recipient=await queries.findReceiver('110-2000');
      });
      await openPending(tester,TransferCheckScreen(from:account,to:recipient,amount:900000,queries:queries,api:api));
      final dynamic state=tester.state(find.byType(TransferCheckScreen));
      state.onSend(); await tester.pumpAndSettle(); await password(tester,'1234');
      expect(find.byType(TransferFailScreen),findsOneWidget);
      final deal=tester.widget<TransferFailScreen>(find.byType(TransferFailScreen)).deal;
      expect(deal.status,'거절'); expect(deal.reason,isNotEmpty); expect(deal.txNo,'');
      await network(tester,() async {
        final response=await http.post(Uri.parse('${env['FINK_AUTH_CONTROL_URL']}/counts/${deal.requestNo}'),headers:{'X-Fixture-Control':env['FINK_AUTH_CONTROL_KEY']!});
        expect(jsonDecode(response.body),{'links':0,'entries':0,'copies':0});
      });
    });
    testWidgets('M31 quota and server errors remain distinct from missing account', (tester) async {
      late dynamic account;
      await network(tester,() async { account=(await queries.readAccounts()).first; });
      await openPending(tester,TransferToScreen(from:account,queries:queries,api:api));
      final dynamic state=tester.state(find.byType(TransferToScreen)); state.no.text='110-2000';
      await network(tester,() async { await control('lookup-limit'); await state.onNext(); });
      expect(state.error,contains('횟수')); expect(state.error,isNot(contains('없는 계좌')));
      await network(tester,() async {
        await control('lookup-reset'); await control('store-fail');
        try { await state.onNext(); } finally { await control('store-restore'); }
      });
      expect(state.error,contains('확인할 수 없습니다')); expect(state.error,isNot(contains('없는 계좌')));
    });
    testWidgets('M27 -> M40 after DB1 copy failure -> same request copy recovery without password', (tester) async {
      await openPending(tester,WithdrawAmountScreen(queries:queries,api:api));
      final dynamic state=tester.state(find.byType(WithdrawAmountScreen)); await loaded(tester,state); state.change(2);
      await network(tester,() async { await control('copy-fail'); });
      state.onSend(); await tester.pumpAndSettle();
      try { await password(tester,'1234'); } finally { await network(tester,() async { await control('copy-restore'); }); }
      expect(find.byType(PendingScreen),findsOneWidget);
      final original=(await api.pending()).single;
      expect(original.passwordRequired,false);
      final dynamic pending=tester.state(find.byType(PendingScreen));
      await network(tester,() async { await pending.onCheck(recover:true); });
      expect(find.byType(WithdrawDoneScreen),findsOneWidget);
      expect(find.byType(PasswordCheckScreen),findsNothing);
      await network(tester,() async {
        final response=await http.post(Uri.parse('${env['FINK_AUTH_CONTROL_URL']}/counts/${original.requestNo}'),headers:{'X-Fixture-Control':env['FINK_AUTH_CONTROL_KEY']!});
        expect(jsonDecode(response.body),{'links':1,'entries':1,'copies':1});
      });
    });
  },skip:enabled ? false : '기존 격리 실행기 FINK_FRONT03B_SCREENS=1 환경에서만 실행합니다');
}
