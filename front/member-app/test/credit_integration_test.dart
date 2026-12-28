// Explicit HTTP fixtures only; this file never executes a bank transaction.
import 'dart:async';
import 'dart:convert';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/credit_api.dart';
import 'package:fink_app/common/ui.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/credit/credit_home.dart';
import 'package:fink_app/screens/credit/credit_manage.dart';
import 'package:fink_app/screens/credit/credit_money.dart';
import 'package:fink_app/screens/credit/credit_widgets.dart';

const cid='11111111-1111-4111-8111-111111111111',op='22222222-2222-4222-8222-222222222222';
String token(String id)=>'${base64Url.encode(utf8.encode('{"alg":"none"}')).replaceAll('=','')}.${base64Url.encode(utf8.encode(jsonEncode({'sub':id,'role':'CUSTOMER','exp':DateTime.now().millisecondsSinceEpoch~/1000+3600}))).replaceAll('=','')}.explicit-test';
http.Response response(Object? body,[int status=200])=>http.Response(jsonEncode(body),status,headers:{'content-type':'application/json; charset=utf-8'});
CreditApi fixture(FutureOr<http.Response> Function(http.Request) fn)=>CreditApi(connection:Client(url:'https://isolated.invalid',transport:MockClient((r)async=>await fn(r))));
Map<String,dynamic> result(String state)=>{'intent':{'intent_id':op,'contract_id':cid,'amount':1000,'kind':'DRAW','state':state},'command':{'payload':{'operationId':op}},'booking':state=='RECONCILED'?[{'principal_after':1000}]:[]};
void main(){
 test('contract dates use Seoul calendar dates for timestamp responses',(){
  expect(creditDate('2027-12-26T15:00:00Z'),'2027-12-27');
  expect(creditDate('2027-12-27'),'2027-12-27');
  expect(creditDate(null),'미확정');
 });
 test('analysis numbers are shown with units instead of raw decimals',(){
  expect(creditFeature('utilization',0.17333333333333334),'17.3%');
  expect(creditFeature('mean_util30','0.17333333333333334'),'17.3%');
  expect(creditFeature('draw_count',3),'3회');
  expect(creditFeature('days_to_maturity',731.0),'731일');
  expect(creditFeature('principal',520000.0),'520,000원');
  expect(creditFeature('principal_trend',-1234.5),'-1,234원');
  expect(creditFeature('cash_in','x'),'확인 필요');
 });
 testWidgets('transaction amounts and calculated interest have different labels',(tester)async{
  await tester.pumpWidget(MaterialApp(home:Scaffold(body:creditRecord({'kind':'DRAW','state':'RECONCILED','amount':10000,'created_at':'2026-12-27T19:32:38Z'}))));
  expect(find.text('거래 금액'),findsOneWidget);expect(find.text('10,000원'),findsOneWidget);expect(find.text('계산 이자'),findsNothing);
  await tester.pumpWidget(MaterialApp(home:Scaffold(body:creditRecord({'business_date':'2026-12-28','amount':'85.47'}))));
  expect(find.text('계산 이자'),findsOneWidget);expect(find.text('85.47원'),findsOneWidget);expect(find.text('거래 금액'),findsNothing);
 });
 setUp((){SharedPreferences.setMockInitialValues({});Session.clear();Session.accessToken=token('7');});
 test('definitively refused draw can be cleared and entered again',()async{
  final api=fixture((_)=>response({'code':'FUNDING_CAPACITY_EXCEEDED','message':'한도를 넘었습니다.'},422));
  await expectLater(api.begin(cid,'DRAW',9000000),throwsA(isA<ApiError>()));
  expect((await api.saved())!['rejected'],true);await api.pending.clearRejected('7');expect(await api.saved(),isNull);
 });
 test('unknown refusal keeps the original request',()async{
  final api=fixture((_)=>response({'code':'CREDIT_UPSTREAM_REJECTED','message':'확인 필요'},503));
  await expectLater(api.begin(cid,'DRAW',1000),throwsA(isA<ApiError>()));
  await expectLater(api.pending.clearRejected('7'),throwsA(isA<ApiError>()));expect(await api.saved(),isNotNull);
 });
 tearDown(Session.clear);
 test('durable request survives response loss and reuses key after reload',()async{
  final bodies=<Map>[];bool first=true;
  final api=fixture((r){if(r.method=='POST'){bodies.add(jsonDecode(r.body));if(first){first=false;throw http.ClientException('explicit response loss');}}return response(result('PREPARED'));});
  await expectLater(api.begin(cid,'DRAW',1000),throwsA(isA<ApiError>()));
  final old=(await api.saved())!;expect(old['operationId'],isNull);expect(old['requestKey'],isNotEmpty);
  await api.recover(old);expect(bodies[0]['requestKey'],bodies[1]['requestKey']);
  final restored=CreditApi(connection:api.connection);await restored.recover((await restored.saved())!);expect(bodies.length,2);
 });
 test('duplicate concurrent clicks have one financial POST',()async{
  final gate=Completer<http.Response>();int posts=0;final started=Completer<void>();
  final api=fixture((r){posts++;started.complete();return gate.future;});final first=api.begin(cid,'DRAW',1000);await started.future;
  await expectLater(api.begin(cid,'DRAW',1000),throwsA(isA<ApiError>()));gate.complete(response(result('PREPARED')));await first;expect(posts,1);
 });
 test('unconfirmed and review operations cannot be discarded',()async{
  final api=fixture((_)=>response(result('PREPARED')));await api.begin(cid,'DRAW',1000);
  for(final state in ['PREPARED','REMOTE_UNKNOWN','REMOTE_CONFIRMED','REVIEW_REQUIRED'])await expectLater(api.pending.acknowledge('7',result(state)),throwsA(isA<ApiError>()));
  expect(await api.saved(),isNotNull);await api.pending.acknowledge('7',result('RECONCILED'));expect(await api.saved(),isNull);
 });
 test('member namespaces and delayed responses stay isolated',()async{
  final gate=Completer<http.Response>(),started=Completer<void>();final api=fixture((_) {started.complete();return gate.future;});final work=api.begin(cid,'DRAW',1000);await started.future;
  Session.clear();Session.accessToken=token('8');gate.complete(response(result('PREPARED')));await expectLater(work,throwsA(isA<ApiError>()));expect(await api.saved(),isNull);expect(await api.pending.read('7'),isNotNull);
 });
 test('PIN JWT OTP and command are never persisted',()async{
  final store=CreditPendingStore();await store.save({'member':'7','contract':cid,'kind':'DRAW','amount':1,'requestKey':'original','password':'do-not-store','otp':'do-not-store','token':'do-not-store','command':{}});
  final raw=(await SharedPreferences.getInstance()).getString(store.key('7'))!;for(final key in ['password','otp','token','command'])expect(jsonDecode(raw).containsKey(key),false);
 });
 test('zero request makes no network call',()async{int calls=0;final api=fixture((_) {calls++;return response({});});await expectLater(api.begin(cid,'DRAW',0),throwsA(isA<ApiError>()));expect(calls,0);});
 test('authorization forwards the server command and real contract path',()async{
  final paths=<String>[];Map? auth;final api=fixture((r){paths.add(r.url.path);if(r.url.path.endsWith('funding-authorizations')){auth=jsonDecode(r.body);return response({'status':'AUTHORIZED'});}return response(result('PREPARED'));});
  final prepared=await api.begin(cid,'DRAW',1000);await api.authorize(prepared,'1234');expect(paths.last,'/api/customer/credit/contracts/$cid/funding-authorizations');expect(auth!['request'],prepared['command']);expect(auth!['password'],'1234');
 });
 testWidgets('prepared transaction opens account password screen and compact refresh without authorizing',(tester)async{
  final api=fixture((r)=>response(result('PREPARED')));
  await api.begin(cid,'DRAW',1000);
  await tester.pumpWidget(MaterialApp(home:CreditMoneyScreen(api:api,contract:{'contract_id':cid},kind:'DRAW',accountLabel:'연결 계좌',recover:true)));
  await tester.pumpAndSettle();
  expect(find.text('기존 거래 결과 확인'),findsNothing);
  expect(tester.getSize(find.byTooltip('거래 상태 새로고침')).width,lessThanOrEqualTo(48));
  await tester.tap(find.text('계좌 비밀번호 인증'));
  await tester.pumpAndSettle();
  expect(find.byType(CreditAccountPasswordScreen),findsOneWidget);
  expect(find.byType(TextField),findsOneWidget);
  expect(find.text('인증하고 계속'),findsOneWidget);
  expect(tester.takeException(),isNull);
 });
 for(final accepted in [false,true])testWidgets('password ${accepted?'success':'failure'} stays visible after submission',(tester)async{
  var authorized=false,authorizationCalls=0;
  final api=fixture((r){
   if(r.url.path.endsWith('/funding-authorizations')){
    authorizationCalls++;
    if(!accepted)return response({'code':'ACCOUNT_PASSWORD_MISMATCH','message':'계좌 비밀번호가 일치하지 않습니다.'},403);
    authorized=true;return response({'status':'AUTHORIZED'});
   }
   return response({...result('PREPARED'),'authorizationReady':authorized,'authorizationExpired':false,'executionEnabled':false});
  });
  await api.begin(cid,'DRAW',1000);
  await tester.pumpWidget(MaterialApp(home:CreditMoneyScreen(api:api,contract:{'contract_id':cid},kind:'DRAW',accountLabel:'연결 계좌',recover:true)));await tester.pumpAndSettle();
  await tester.tap(find.text('계좌 비밀번호 인증'));await tester.pumpAndSettle();
  await tester.enterText(find.byType(TextField),'1234');
  await tester.pump();
  await tester.ensureVisible(find.text('인증하고 계속'));await tester.tap(find.text('인증하고 계속'));await tester.pumpAndSettle();
  expect(authorizationCalls,1);
  if(accepted){
   expect(find.text('계좌 인증 완료 · 처리 대기'),findsOneWidget);
   expect(find.text('계좌 비밀번호 인증'),findsNothing);
  }else{
   expect(find.text('계좌 비밀번호가 일치하지 않습니다.'),findsOneWidget);
  }
  expect(tester.takeException(),isNull);
 });
 testWidgets('expired authorization prevents repeated password entry',(tester)async{
  final api=fixture((_)=>response({...result('PREPARED'),'authorizationReady':false,'authorizationExpired':true,'executionEnabled':false}));
  await api.begin(cid,'DRAW',1000);
  await tester.pumpWidget(MaterialApp(home:CreditMoneyScreen(api:api,contract:{'contract_id':cid},kind:'DRAW',accountLabel:'연결 계좌',recover:true)));await tester.pumpAndSettle();
  expect(find.text('계좌 비밀번호 인증'),findsNothing);
  expect(find.textContaining('인증 유효시간이 지났습니다'),findsOneWidget);
  expect(find.textContaining('Worker가 비활성화'),findsOneWidget);
 });
 test('confirmed nonexecution can be acknowledged without treating it as a payment',()async{
  final api=fixture((_)=>response({...result('REVIEW_REQUIRED'),'definitivelyRejected':true}));
  final outcome=await api.begin(cid,'DRAW',1000);
  expect(outcome['booking'],isEmpty);
  await api.pending.acknowledge('7',outcome);
  expect(await api.saved(),isNull);
 });
 test('unconfirmed review cannot clear an operation',()async{
  final api=fixture((_)=>response(result('REVIEW_REQUIRED')));
  final outcome=await api.begin(cid,'DRAW',1000);
  await expectLater(api.pending.acknowledge('7',outcome),throwsA(isA<ApiError>()));
  expect(await api.saved(),isNotNull);
 });
 testWidgets('new customer sees product and no invented account', (tester)async{
  tester.view.physicalSize=const Size(390,844);tester.view.devicePixelRatio=1;addTearDown(tester.view.resetPhysicalSize);addTearDown(tester.view.resetDevicePixelRatio);
  final api=fixture((_)=>response([]));await tester.pumpWidget(MaterialApp(home:CreditHomeScreen(api:api)));await tester.pumpAndSettle();
  expect(find.text('Fink! CREDIT LINE'),findsOneWidget);expect(find.text('3,000만원'),findsOneWidget);expect(tester.takeException(),isNull);
 });
 testWidgets('reopened agreement restores the sent challenge without another SMS',(tester)async{
  Map? verification;
  final app={'application_id':op,'status':'AGREED','conditions_version':'conditions-fixture'};
  final api=fixture((r){
   if(r.url.path.endsWith('/terms'))return response({'conditions':app,'terms':[], 'otpChallenge':{'challengeId':'existing-sent-challenge'}});
   expect(r.url.path.endsWith('/otp/verify'),isTrue);
   verification=jsonDecode(r.body);
   return response({'status':'VERIFIED'});
  });
  await tester.pumpWidget(MaterialApp(home:CreditAgreementScreen(api:api,application:app)));await tester.pumpAndSettle();
  expect(find.text('인증번호 확인'),findsOneWidget);
  await tester.enterText(find.byType(TextField),'123456');
  await tester.ensureVisible(find.text('인증번호 확인'));await tester.tap(find.text('인증번호 확인'));await tester.pumpAndSettle();
  expect(verification!['challengeId'],'existing-sent-challenge');
 });
 testWidgets('approved application uses purpose OTP and exact activation contract',(tester)async{
  final paths=<String>[];final app={'application_id':op,'pending_contract_id':cid,'conditions_version':'conditions-fixture','approved_limit':1000000,'approved_rate':.06};
  final api=fixture((r){paths.add(r.url.path);if(r.url.path.endsWith('/terms'))return response({'conditions':app,'terms':[{'terms_version':'explicit-terms','body':'격리 약관 fixture'}]});if(r.url.path.endsWith('/challenges'))return response({'challengeId':'explicit-otp-challenge'});return response({'status':'VERIFIED'});});
  await tester.pumpWidget(MaterialApp(home:CreditAgreementScreen(api:api,application:app)));await tester.pumpAndSettle();
  await tester.ensureVisible(find.byType(CheckboxListTile));await tester.tap(find.byType(CheckboxListTile));await tester.pump();
  await tester.ensureVisible(find.text('약정 동의'));await tester.tap(find.text('약정 동의'));await tester.pumpAndSettle();
  await tester.ensureVisible(find.text('SMS 인증번호 요청'));await tester.tap(find.text('SMS 인증번호 요청'));await tester.pumpAndSettle();
  await tester.enterText(find.byType(TextField),'123456');await tester.ensureVisible(find.text('인증번호 확인'));await tester.tap(find.text('인증번호 확인'));await tester.pumpAndSettle();
  await tester.ensureVisible(find.text('계약 활성화'));await tester.tap(find.text('계약 활성화'));await tester.pumpAndSettle();expect(paths,contains('/api/customer/credit/contracts/$cid/activate'));expect(tester.takeException(),isNull);
 });
 testWidgets('active contract shows actual principal and no raw UUID', (tester)async{
  final c={'contract_id':cid,'status':'ACTIVE','agreed_limit':1000000,'used_principal':300000,'available_limit':700000,'annual_rate':.06,'payment_day':10,'effective_maturity':'2027-12-01'};
  final api=fixture((r)=>response(r.url.path.endsWith('/contracts')?[c]:r.url.path.endsWith(cid)?c:[]));
  await tester.pumpWidget(MaterialApp(home:CreditHomeScreen(api:api)));await tester.pumpAndSettle();expect(find.text('700,000원'),findsWidgets);expect(find.text('300,000원'),findsNothing);expect(find.text(cid),findsNothing);expect(tester.takeException(),isNull);
  Session.clear();Session.accessToken=token('8');await tester.pumpAndSettle();expect(find.text('로그인 상태가 변경됐습니다.'),findsOneWidget);
 });
 for(final band in ['INSUFFICIENT','LOW'])testWidgets('analysis displays actual $band result without invented score',(tester)async{
  final result={'band':band,'score':band=='LOW' ? 0.1 : null,'observed_days':band=='LOW'?90:1,'model_version':'explicit-model-fixture','as_of':'2026-12-01','summary':{'guidance':[]},'report':{'daily':[]}};
  final api=fixture((_)=>response([{'job_id':op,'status':'SUCCEEDED','as_of':'2026-12-01','result':result}]));
  await tester.pumpWidget(MaterialApp(home:CreditAnalysisScreen(api:api,contract:{'contract_id':cid})));await tester.pumpAndSettle();expect(find.text(band=='LOW'?'낮음':'금융 이력이 부족합니다'),findsOneWidget);expect(find.text('0.0%'),findsNothing);expect(tester.takeException(),isNull);
 });
 testWidgets('unknown transaction renders recovery not success',(tester)async{
  final api=fixture((_)=>response(result('REMOTE_UNKNOWN')));await api.pending.save({'member':'7','contract':cid,'kind':'DRAW','amount':1000,'requestKey':'same','operationId':op});
  await tester.pumpWidget(MaterialApp(home:CreditMoneyScreen(api:api,contract:{'contract_id':cid},kind:'DRAW',accountLabel:'내 연결 계좌',recover:true)));await tester.pump();await tester.pump(const Duration(milliseconds:100));
  expect(find.text('은행 처리 결과 확인 중'),findsOneWidget);expect(find.text('거래 완료'),findsNothing);await tester.pumpWidget(const SizedBox());
 });
}
