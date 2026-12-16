import 'dart:async';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/testing.dart';
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/transfer/transfer_to.dart';
import 'package:fink_app/screens/transfer/transfer_amount.dart';
import 'package:fink_app/screens/transfer/transfer_check.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'package:fink_app/screens/money/withdraw_amount.dart';
import 'transfer_pending_test.dart' show openPending;
import 'transfer_recovery_test.dart' show testCustomerToken, transferJson;
import 'widget_test.dart' show loadFont;

Account source() => Account(id:123,no:'110-1000',name:'계좌',balance:null,readOnly:true);
class RecipientQueries extends AccountApi {
  final results=<String,Completer<Receiver?>>{};
  bool failRecent=false;
  RecipientQueries():super(useServer:true);
  @override Future<List<Receiver>> readRecent() async {
    if(failRecent) throw ApiError('RECIPIENT_UNAVAILABLE','최근 조회 장애');
    return [];
  }
  @override Future<Receiver?> findReceiver(String no) => (results[no] ??= Completer<Receiver?>()).future;
}
class AccountQueries extends RecipientQueries {
  final accounts=[source(),Account(id:456,no:'110-456',name:'계좌',balance:null,readOnly:true)];
  @override Future<List<Account>> readAccounts() async => accounts;
  @override Future<void> readBalance(Account account) async { account.balance=0; account.balanceState='사본 잔액'; }
}
void main() {
  setUpAll(loadFont);
  setUp(() { Session.accessToken=testCustomerToken(); });
  tearDown(Session.clear);
  test('real recipient adapter uses POST and canonical masked response, never Sample', () async {
    final calls=<String>[];
    final queries=AccountApi(useServer:true,connection:Client(url:'http://127.0.0.1:19402',transport:MockClient((r) async {
      calls.add('${r.method} ${r.url.path}');
      return transferJson(r.method=='POST' ? {'accountNo':'110-2000','name':'김*수'} : [{'accountNo':'110-2000','name':'김*수'}]);
    })));
    expect((await queries.findReceiver('110-2000'))!.name,'김*수');
    expect((await queries.readRecent()).single.no,'110-2000');
    expect(calls,['POST /api/customer/transfers/recipients/lookup','GET /api/customer/transfers/recipients/recent']);
  });
  for(final item in [('RESOURCE_NOT_FOUND',404),('RECIPIENT_LOOKUP_LIMIT',429),('RECIPIENT_UNAVAILABLE',503)]) {
    test('${item.$1}: only exact missing account becomes null; other failures remain errors', () async {
      final queries=AccountApi(useServer:true,connection:Client(url:'http://127.0.0.1:19402',transport:MockClient((r) async => transferJson({'code':item.$1,'message':item.$1},item.$2))));
      if(item.$2==404) { expect(await queries.findReceiver('110-2000'),isNull); }
      else { await expectLater(queries.findReceiver('110-2000'),throwsA(isA<ApiError>())); }
      await expectLater(queries.readRecent(),throwsA(isA<ApiError>()));
    });
  }
  testWidgets('changed account invalidates late lookup and duplicate click is blocked', (tester) async {
    final queries=RecipientQueries();
    await openPending(tester,TransferToScreen(from:source(),queries:queries));
    final dynamic state=tester.state(find.byType(TransferToScreen));
    state.no.text='110-2000'; final first=state.onNext();
    await state.onNext(); expect(queries.results.length,1);
    state.no.text='110-3000'; final second=state.onNext();
    queries.results['110-3000']!.complete(Receiver('110-3000','최*수'));
    await second; await tester.pumpAndSettle();
    queries.results['110-2000']!.complete(Receiver('110-2000','김*수'));
    await first; await tester.pumpAndSettle();
    expect(tester.widget<TransferAmountScreen>(find.byType(TransferAmountScreen)).to.no,'110-3000');
    expect(tester.takeException(),isNull);
  });
  testWidgets('recent failure is visible; same-account is local; missing account is distinct', (tester) async {
    final queries=RecipientQueries()..failRecent=true;
    await openPending(tester,TransferToScreen(from:source(),queries:queries));
    expect(find.textContaining('최근 계좌 조회 실패'),findsOneWidget);
    final dynamic state=tester.state(find.byType(TransferToScreen));
    state.no.text='1101000'; await state.onNext();
    expect(state.error,contains('같은 계좌')); expect(queries.results,isEmpty);
    state.no.text='110-404'; final lookup=state.onNext();
    queries.results['110-404']!.complete(null); await lookup;
    expect(state.error,contains('없는 계좌번호'));
  });
  testWidgets('member switch discards pending recipient and hides former account', (tester) async {
    final queries=RecipientQueries();
    await openPending(tester,TransferToScreen(from:source(),queries:queries));
    final dynamic state=tester.state(find.byType(TransferToScreen));
    state.no.text='110-2000'; final lookup=state.onNext();
    Session.accessToken=testCustomerToken(8);
    queries.results['110-2000']!.complete(Receiver('110-2000','김*수')); await lookup;
    await tester.pumpAndSettle();
    expect(find.byType(TransferAmountScreen),findsNothing);
    expect(find.text('같은 회원으로 다시 로그인해 주세요'),findsOneWidget);
  });
  testWidgets('ordinary server-read mode cannot open the financial password submission flow', (tester) async {
    await openPending(tester,TransferCheckScreen(from:source(),to:Receiver('110-2000','김*수'),amount:2,queries:RecipientQueries()));
    final dynamic state=tester.state(find.byType(TransferCheckScreen));
    await state.onSend(); await tester.pumpAndSettle();
    expect(find.byType(PasswordCheckScreen),findsNothing);
  });
  testWidgets('withdrawal retains selected account ID and loads zero balance without enabling writes', (tester) async {
    final queries=AccountQueries();
    await openPending(tester,WithdrawAmountScreen(account:queries.accounts[1],queries:queries));
    final dynamic state=tester.state(find.byType(WithdrawAmountScreen));
    expect(state.account.id,456); expect(state.account.balance,0);
    state.change(2); await state.onSend(); await tester.pumpAndSettle();
    expect(find.byType(PasswordCheckScreen),findsNothing);
  });
  test('unmasked recipient and wrong account response are rejected', () async {
    for(final row in [{'accountNo':'110-2000','name':'실명전체'}, {'accountNo':'110-3000','name':'김*수'}]) {
      final queries=AccountApi(useServer:true,connection:Client(url:'http://127.0.0.1:19402',transport:MockClient((_) async=>transferJson(row))));
      await expectLater(queries.findReceiver('110-2000'),throwsA(isA<ApiError>()));
    }
  });
}
