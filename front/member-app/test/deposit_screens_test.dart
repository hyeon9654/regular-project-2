import 'package:flutter_test/flutter_test.dart';
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/money/deposit_amount.dart';
import 'package:fink_app/screens/money/deposit_check.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'transfer_pending_test.dart' show openPending;
import 'transfer_recovery_test.dart' show testCustomerToken, isolatedApi, transferJson;
import 'widget_test.dart' show loadFont;

class DepositQueries extends AccountApi {
  final accounts=[Account(id:123,no:'110-123',name:'계좌',balance:null,readOnly:true),Account(id:456,no:'110-456',name:'계좌',balance:null,readOnly:true)];
  DepositQueries():super(useServer:true);
  @override Future<List<Account>> readAccounts() async => accounts;
  @override Future<void> readBalance(Account account) async { account.balance=0; }
}
void main() {
  setUpAll(loadFont);
  setUp(() { Session.accessToken=testCustomerToken(); });
  tearDown(Session.clear);
  testWidgets('ordinary server-read mode never deposits with Sample or a fake approval', (tester) async {
    final queries=DepositQueries();
    await openPending(tester,DepositCheckScreen(account:queries.accounts.first,amount:300,queries:queries,depositReference:'NOT-AN-APPROVAL'));
    final dynamic state=tester.state(find.byType(DepositCheckScreen));
    expect(state.canSend,false);
    await state.onSend(); await state.send('1234', null); await tester.pumpAndSettle();
    expect(find.byType(PasswordCheckScreen),findsNothing);
  });
  testWidgets('missing approval prevents even isolated POST and preserves no transaction original', (tester) async {
    var calls=0;
    final queries=DepositQueries();
    final api=isolatedApi((_) { calls++; return transferJson(null); },queries:queries);
    await openPending(tester,DepositCheckScreen(account:queries.accounts.first,amount:300,queries:queries,api:api));
    final dynamic state=tester.state(find.byType(DepositCheckScreen)); await state.onSend();
    expect(state.error,contains('승인번호')); expect(calls,0); expect(await api.pending(),isEmpty);
  });
  testWidgets('M23 keeps actual selected account and passes approval only as context to M24', (tester) async {
    final queries=DepositQueries(); final api=isolatedApi((_)=>throw StateError('no POST'),queries:queries);
    await openPending(tester,DepositAmountScreen(account:queries.accounts.last,queries:queries,api:api,depositReference:'FIXTURE-REFERENCE'));
    final dynamic state=tester.state(find.byType(DepositAmountScreen));
    expect(state.account.id,456); expect(state.account.balance,0);
    state.change(300); await tester.pump(); await tester.tap(find.text('다음')); await tester.pumpAndSettle();
    final screen=tester.widget<DepositCheckScreen>(find.byType(DepositCheckScreen));
    expect(screen.account.id,456); expect(screen.depositReference,'FIXTURE-REFERENCE');
  });
  testWidgets('member change hides previous account and blocks approval reuse', (tester) async {
    final queries=DepositQueries(); final api=isolatedApi((_)=>throw StateError('no POST'),queries:queries);
    await openPending(tester,DepositCheckScreen(account:queries.accounts.first,amount:300,queries:queries,api:api,depositReference:'FIXTURE-REFERENCE'));
    final dynamic state=tester.state(find.byType(DepositCheckScreen));
    Session.accessToken=testCustomerToken(8); await tester.pumpAndSettle(); await state.onSend();
    expect(find.text('같은 회원으로 다시 로그인해 주세요'),findsOneWidget); expect(find.byType(PasswordCheckScreen),findsNothing);
  });
}
