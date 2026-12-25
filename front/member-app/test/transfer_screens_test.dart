import 'dart:async';
import 'dart:convert';
import 'package:flutter/widgets.dart' show SizedBox;
import 'package:flutter_test/flutter_test.dart';
import 'package:http/testing.dart';
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/data/models.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/transfer/transfer_to.dart';
import 'package:fink_app/screens/transfer/transfer_amount.dart';
import 'package:fink_app/screens/transfer/transfer_check.dart';
import 'package:fink_app/screens/transfer/transfer_result.dart';
import 'package:fink_app/screens/money/password_check.dart';
import 'package:fink_app/screens/money/withdraw_amount.dart';
import 'transfer_pending_test.dart' show openPending;
import 'transfer_recovery_test.dart'
    show isolatedApi, receiptJson, RefreshQueries, testCustomerToken, transferJson;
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
  for (final responseLost in [false, true]) {
    testWidgets('이체 사전 검사 후 비밀번호 한 번 입력, 응답 유실=$responseLost', (tester) async {
      final queries = RefreshQueries();
      final calls = <String>[];
      final checkedBodies = <Map<String, dynamic>>[];
      final lookupPaths = <String>[];
      late Map<String, dynamic> executedBody;
      late String requestNo;
      final api = isolatedApi((request) async {
        if (request.method == 'GET') {
          calls.add('lookup');
          lookupPaths.add(request.url.path);
          return transferJson({...receiptJson(requestNo, '완료'),
            'accountId': 123, 'requestType': '이체', 'amount': 2, 'toAccountNo': '110-2000'});
        }
        final body = jsonDecode(request.body) as Map<String, dynamic>;
        if (request.url.path.endsWith('/preflight')) {
          calls.add('preflight');
          checkedBodies.add(body);
          if (checkedBodies.length == 1) {
            requestNo = body['requestNo'] as String;
            return transferJson({'code': 'FDS_PENDING', 'message': 'fixture'}, 503);
          }
          return transferJson({'requestNo': requestNo, 'ready': true});
        }
        calls.add('execute');
        executedBody = body;
        return responseLost
            ? transferJson({'code': 'RESULT_UNCONFIRMED', 'message': 'fixture'}, 503)
            : transferJson(receiptJson(requestNo, '완료'));
      }, queries: queries);
      await openPending(tester, TransferCheckScreen(from: source(),
          to: Receiver('110-2000', '김*수'), amount: 2, queries: queries, api: api));
      final dynamic state = tester.state(find.byType(TransferCheckScreen));
      final Future<void> first = state.onSend();
      await state.onSend();
      await tester.pump();
      expect(find.byType(PasswordCheckScreen), findsNothing);
      expect(calls, ['preflight']);
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      await tester.pump(const Duration(seconds: 1));
      await tester.pumpAndSettle();
      expect(calls, ['preflight', 'preflight'], reason: state.error.toString());
      expect(checkedBodies.first.containsKey('accountPassword'), isFalse);
      expect(checkedBodies.last, checkedBodies.first);
      expect(find.byType(PasswordCheckScreen), findsOneWidget);
      final dynamic keypad = tester.state(find.byType(PasswordCheckScreen));
      for (final digit in '1234'.split('')) {
        keypad.onNumber(digit);
      }
      await tester.pumpAndSettle();
      await first;
      expect(find.byType(TransferDoneScreen), findsOneWidget);
      expect(executedBody.remove('accountPassword'), '1234');
      expect(executedBody, checkedBodies.first);
      expect(calls, ['preflight', 'preflight', 'execute', if (responseLost) 'lookup']);
      expect(lookupPaths, [if (responseLost) '/api/customer/transfers/$requestNo']);
      expect(tester.takeException(), isNull);
    });
  }
  testWidgets('사전 검사 보류와 화면 이탈은 비밀번호 창과 신규 이체를 막지 않는다', (tester) async {
    final paths = <String>[];
    final queries = RefreshQueries();
    final api = isolatedApi((request) {
      paths.add(request.url.path);
      return paths.length == 1
          ? transferJson({'code': 'FDS_HELD', 'message': '보류'}, 409)
          : transferJson({'code': 'FDS_PENDING', 'message': '검사 중'}, 503);
    });
    await openPending(tester, TransferCheckScreen(from: source(),
        to: Receiver('110-2000', '김*수'), amount: 2, queries: queries, api: api));
    final dynamic state = tester.state(find.byType(TransferCheckScreen));
    await state.onSend();
    await tester.pump();
    expect(find.byType(PasswordCheckScreen), findsNothing);
    final Future<void> checking = state.onSend();
    await tester.pump();
    await tester.pump();
    expect(paths, hasLength(2), reason: state.error.toString());
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 1));
    await checking;
    expect(paths, List.filled(2, '/api/customer/transfers/preflight'));
    expect(await api.pending(), isEmpty);
    final next = await api.prepare(accountId: 123, requestType: '이체',
        amount: '3', toAccountNo: '110-3000', preview: true);
    expect(next.original!.amount, '3');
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
