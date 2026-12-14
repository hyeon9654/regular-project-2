// Existing disposable approval table only. Real BCrypt/JWT/mTLS/PG; fixture FDS approval.
import 'dart:convert';
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/common/ui.dart';
import 'package:fink_app/screens/money/deposit_amount.dart';
import 'package:fink_app/screens/money/deposit_check.dart';
import 'package:fink_app/screens/money/deposit_result.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'package:fink_app/screens/status/pending.dart';
import 'transfer_screens_server_test.dart' show FixtureWidgetClient;
import 'transfer_pending_test.dart' show openPending;
import 'widget_test.dart' show loadFont;

class DepositClient extends FixtureWidgetClient {
  bool loseNext=false;
  final passwordPresent=<bool>[];
  DepositClient(super.endpoint);
  @override Future<dynamic> postJson(String path,String? body) async {
    if(path=='/api/customer/transfers') passwordPresent.add((jsonDecode(body!) as Map).containsKey('accountPassword'));
    final data=await super.postJson(path,body);
    if(loseNext && path=='/api/customer/transfers') {
      loseNext=false;
      throw ApiError('NO_ANSWER','격리 테스트 응답 유실'); // Server committed; discard only this real response.
    }
    return data;
  }
}
void main() {
  final env=Platform.environment;
  final enabled=env['FINK_AUTH_URL']!=null;
  setUpAll(loadFont);
  group('actual isolated deposit screens and existing approval originals', () {
    late DepositClient connection;
    late AccountApi queries;
    late TransferApi api;
    HttpOverrides? previous;
    Future<void> network(WidgetTester tester,Future<void> Function() action) async {
      await tester.runAsync(action); await tester.pumpAndSettle();
    }
    Future<void> control(String action) async {
      final response=await http.post(Uri.parse('${env['FINK_AUTH_CONTROL_URL']}/$action'),headers:{'X-Fixture-Control':env['FINK_AUTH_CONTROL_KEY']!});
      expect(response.statusCode,200);
    }
    Future<void> counts(String no,int expected) async {
      final response=await http.post(Uri.parse('${env['FINK_AUTH_CONTROL_URL']}/counts/$no'),headers:{'X-Fixture-Control':env['FINK_AUTH_CONTROL_KEY']!});
      expect(jsonDecode(response.body),{'links':expected,'entries':expected,'copies':expected});
    }
    Future<Account> account(WidgetTester tester) async {
      late Account selected;
      await network(tester,() async { selected=(await queries.readAccounts()).firstWhere((a)=>a.id==1); });
      return selected;
    }
    Future<void> checkScreen(WidgetTester tester,String? reference,{int amount=300}) async {
      final selected=await account(tester);
      await openPending(tester,DepositCheckScreen(account:selected,amount:amount,queries:queries,api:api,depositReference:reference));
    }
    Future<void> start(WidgetTester tester) async {
      final dynamic state=tester.state(find.byType(DepositCheckScreen)); state.onSend(); await tester.pumpAndSettle();
    }
    Future<void> password(WidgetTester tester,String input) async {
      final dynamic state=tester.state(find.byType(PasswordCheckScreen));
      await network(tester,() async { state.pin=input; await state.onFull(); });
    }
    setUp(() async {
      previous=HttpOverrides.current; HttpOverrides.global=null;
      Session.accessToken=env['FINK_AUTH_TOKEN']!;
      connection=DepositClient(env['FINK_AUTH_URL']!);
      queries=AccountApi(useServer:true,connection:connection);
      api=TransferApi.isolated(connection:connection,store:MemoryTransferRecoveryStore(),queries:queries);
      await control('unlock');
    });
    tearDown(() { connection.transport.close(); Session.clear(); HttpOverrides.global=previous; });
    testWidgets('M23-M25 approved deposit: wrong password reentry preserves original and refreshes reads', (tester) async {
      await openPending(tester,DepositAmountScreen(queries:queries,api:api,depositReference:'AUTH-TEST-APPROVAL'));
      final dynamic amount=tester.state(find.byType(DepositAmountScreen));
      for(var i=0;i<100 && amount.account==null;i++) {
        await tester.runAsync(()=>Future<void>.delayed(const Duration(milliseconds:50))); await tester.pump(const Duration(milliseconds:50));
      }
      expect(amount.account,isNotNull,reason:amount.error);
      amount.change(300); await tester.pump(); await tester.tap(find.text('다음')); await tester.pumpAndSettle();
      await start(tester); await password(tester,'9999');
      final pending=(await api.pending()).single;
      expect(pending.code,'ACCOUNT_PASSWORD_MISMATCH'); expect(Session.customerId,'7');
      expect(pending.original!.depositReference,'AUTH-TEST-APPROVAL');
      await password(tester,'1234'); expect(find.byType(DepositDoneScreen),findsOneWidget);
      final deal=tester.widget<DepositDoneScreen>(find.byType(DepositDoneScreen)).deal;
      expect(deal.requestNo,pending.requestNo); expect(deal.amount,300); expect(deal.after,1300);
      await network(tester,() async {
        await counts(deal.requestNo,1);
        expect((await queries.readDeals(amount.account,'전체',0,10)).any((d)=>d.txNo==deal.txNo),true);
      });
      expect(amount.account.copyBalance.balanceAfter,1300);
      expect(pending.original!.jsonBody.contains('accountPassword'),false);
    });
    testWidgets('missing approval: M24 blocks and direct API creates no ledger', (tester) async {
      await checkScreen(tester,null); await start(tester);
      final dynamic state=tester.state(find.byType(DepositCheckScreen));
      expect(state.error,contains('승인번호')); expect(connection.passwordPresent,isEmpty);
      await network(tester,() async {
        final no=api.makeRequestNo();
        await expectLater(connection.post('/api/customer/transfers',{'requestNo':no,'accountId':1,'requestType':'입금','amount':300,'accountPassword':'1234'}),throwsA(isA<ApiError>().having((e)=>e.statusCode,'status',400)));
        await counts(no,0);
      });
    });
    for(final entry in [('AUTH-NOT-FOUND',300),('AUTH-DEPOSIT-OTHER-MEMBER',300),('AUTH-DEPOSIT-OTHER-ACCOUNT',300),('AUTH-TEST-APPROVAL',301)]) {
      testWidgets('${entry.$1}/${entry.$2}: invalid reference/member/account/amount -> M26', (tester) async {
        await checkScreen(tester,entry.$1,amount:entry.$2); await start(tester); await password(tester,'1234');
        expect(find.byType(DepositFailScreen),findsOneWidget);
        final deal=tester.widget<DepositFailScreen>(find.byType(DepositFailScreen)).deal;
        expect(deal.status,'거절'); expect(deal.txNo,'');
        await network(tester,() async { await counts(deal.requestNo,0); });
      });
    }
    testWidgets('same approval with different request numbers cannot deposit twice', (tester) async {
      await checkScreen(tester,'AUTH-DEPOSIT-REUSE'); await start(tester); await password(tester,'1234');
      final first=tester.widget<DepositDoneScreen>(find.byType(DepositDoneScreen)).deal;
      await tester.pumpWidget(const SizedBox());
      await checkScreen(tester,'AUTH-DEPOSIT-REUSE'); await start(tester); await password(tester,'1234');
      expect(find.byType(PendingScreen),findsOneWidget);
      final duplicate=(await api.pending()).single;
      expect(duplicate.requestNo,isNot(first.requestNo)); expect(duplicate.code,'REQUEST_CONFLICT');
      final dynamic pending=tester.state(find.byType(PendingScreen));
      await network(tester,() async { await pending.onCheck(); });
      expect(find.byType(DepositFailScreen),findsOneWidget);
      await network(tester,() async { await counts(first.requestNo,1); await counts(duplicate.requestNo,0); });
    });
    for(final item in [('AUTH-DEPOSIT-LOSS',false),('AUTH-DEPOSIT-COPY',true)]) {
      testWidgets('${item.$1}: M40 recovery keeps original and creates one ledger only', (tester) async {
        await checkScreen(tester,item.$1);
        if(item.$2) { await network(tester,() async { await control('copy-fail'); }); }
        else { connection.loseNext=true; }
        await start(tester);
        try { await password(tester,'1234'); }
        finally { if(item.$2) await network(tester,() async { await control('copy-restore'); }); }
        expect(find.byType(PendingScreen),findsOneWidget);
        final original=(await api.pending()).single;
        expect(original.passwordRequired,false); expect(original.original!.depositReference,item.$1);
        final dynamic pending=tester.state(find.byType(PendingScreen));
        await network(tester,() async { await pending.onCheck(recover:true); });
        expect(find.byType(DepositDoneScreen),findsOneWidget); expect(find.byType(PasswordCheckScreen),findsNothing);
        expect(connection.passwordPresent,item.$2 ? [true,false] : [true]);
        await network(tester,() async { await counts(original.requestNo,1); });
      });
    }
  },skip:enabled ? false : '기존 격리 실행기 FINK_FRONT03C_SCREENS=1에서만 실행합니다');
}
