import 'dart:async';
import 'package:fink_app/api/account_api.dart';
import 'package:fink_app/api/auth_api.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/member_api.dart';
import 'package:fink_app/common/ui.dart';
import 'package:fink_app/data/session.dart';
import 'package:fink_app/screens/home/home.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'account_reads_test.dart' show jsonResponse,copyJson,historyJson;
import 'widget_test.dart' show loadFont,word;

Client fixture(FutureOr<http.Response> Function(http.Request) fn)=>Client(url:'https://fixture.invalid',transport:MockClient((r) async => await fn(r)));
void main(){
 setUpAll(loadFont);
 setUp((){joinExample=false;Session.clear();SharedPreferences.setMockInitialValues({});});
 tearDown(Session.clear);
 test('real login obtains actual member and never keeps previous name',()async{
  Session.memberName='Previous';Session.joined=true;
  final c=fixture((r)=>r.method=='POST'?jsonResponse({'accessToken':'fixture-token'}):jsonResponse({'name':'Current'}));
  await AuthApi(connection:c).login('000000');expect(Session.memberName,'Current');
 });
 test('member failure clears partially established login',()async{
  final c=fixture((r)=>r.method=='POST'?jsonResponse({'accessToken':'fixture-token'}):jsonResponse({'code':'LEDGER_DOWN','message':'unavailable'},503));
  await expectLater(AuthApi(connection:c).login('000000'),throwsA(isA<ApiError>()));expect(Session.accessToken,isEmpty);expect(Session.memberName,isEmpty);
 });
 test('late member response cannot rename new account',()async{
  final pending=Completer<http.Response>();Session.accessToken='old';
  final future=MemberApi(connection:fixture((_)=>pending.future)).readMyInfo();
  Session.clear();Session.accessToken='new';Session.memberName='New';pending.complete(jsonResponse({'name':'Old'}));
  await expectLater(future,throwsA(isA<ApiError>()));expect(Session.memberName,'New');
 });
 test('late login cannot replace new session',()async{
  final pending=Completer<http.Response>();final future=AuthApi(connection:fixture((_)=>pending.future)).login('000000');
  Session.clear();Session.accessToken='new';Session.memberName='New';pending.complete(jsonResponse({'accessToken':'old-token'}));
  await expectLater(future,throwsA(isA<ApiError>()));expect(Session.accessToken,'new');expect(Session.memberName,'New');
 });
 for(final count in [0,1,2]){
  testWidgets('real home $count accounts and actual identity',(t)async{
   final c=fixture((r){
    if(r.url.path.endsWith('/me'))return jsonResponse({'name':'Actual'});
    if(r.url.path=='/api/customer/accounts')return jsonResponse(List.generate(count,(i)=>{'accountId':123+i,'accountNo':'110-${123+i}'}));
    if(r.url.path.endsWith('/balance/copy'))return jsonResponse(copyJson(account:r.url.path.contains('/124/')?124:123,balance:700));
    return jsonResponse(count==1?[historyJson()]:[]);
   });
   await t.pumpWidget(MaterialApp(home:HomeScreen(api:AccountApi(useServer:true,connection:c))));await t.pumpAndSettle();
   expect(find.text('Actual님, 안녕하세요'),findsOneWidget);expect(find.textContaining('홍길동'),findsNothing);expect(find.text('110-234-567890'),findsNothing);
   if(count==0){expect(find.text('계좌 개설을 눌러 통장을 만들어 주세요'),findsOneWidget);}else if(count==1){expect((t.state(find.byType(HomeScreen)) as dynamic).deals.single.amount,-200);expect(find.text('거래내역이 없습니다'),findsNothing);}else{expect(find.text('거래내역이 없습니다'),findsOneWidget);}
  });
 }
 for(final failed in ['me','accounts','balance','history']){
  testWidgets('home $failed failure never substitutes fixtures',(t)async{
   final c=fixture((r){final p=r.url.path;
    if((failed=='me'&&p.endsWith('/me'))||(failed=='accounts'&&p=='/api/customer/accounts')||(failed=='balance'&&p.endsWith('/balance/copy'))||(failed=='history'&&p.contains('/history')))return jsonResponse({'code':'LEDGER_DOWN','message':'fixture unavailable'},503);
    if(p.endsWith('/me'))return jsonResponse({'name':'Actual'});
    if(p=='/api/customer/accounts')return jsonResponse([{'accountId':123,'accountNo':'110-123'}]);
    if(p.endsWith('/balance/copy'))return jsonResponse(copyJson());
    return jsonResponse([]);
   });
   await t.pumpWidget(MaterialApp(home:HomeScreen(api:AccountApi(useServer:true,connection:c))));await t.pumpAndSettle();
   expect(find.textContaining('홍길동'),findsNothing);expect(find.textContaining('1,284,500'),findsNothing);expect(find.text('110-234-567890'),findsNothing);
   if(failed=='balance'){expect(find.textContaining('fixture unavailable'),findsWidgets);}else{expect(word('fixture unavailable'),findsWidgets);}
  });
 }
 testWidgets('account switch removes cards before late old response',(t)async{
  final pending=Completer<http.Response>();var first=true;
  final c=fixture((r){if(r.url.path.endsWith('/me'))return jsonResponse({'name':first?'Old':'New'});if(first)return pending.future;return jsonResponse([]);});
  Session.accessToken='old';await t.pumpWidget(MaterialApp(home:HomeScreen(api:AccountApi(useServer:true,connection:c))));await t.pump();
  first=false;Session.clear();Session.accessToken='new';await t.pumpAndSettle();pending.complete(jsonResponse([{'accountId':999,'accountNo':'OLD-ACCOUNT'}]));await t.pumpAndSettle();
  expect(find.text('New님, 안녕하세요'),findsOneWidget);expect(find.text('OLD-ACCOUNT'),findsNothing);
 });
 test('default service mode has no implicit examples',(){
  if(!const bool.fromEnvironment('IS_EXAMPLE')){expect(isExample,isFalse);expect(serverReads,isTrue);}
  expect(serverTransfers, isFalse);
 });
}
