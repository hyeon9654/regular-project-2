import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:fink_credit_member/credit_state.dart';
import 'package:fink_credit_member/finance_view.dart';
import 'package:fink_credit_member/pending_storage_stub.dart' as storage;

void main(){
 final today=DateTime(2026,12,27);
 test('application stages use real server states',(){
  expect(creditStage(null,null,today),CreditStage.none);
  for(final row in {'SUBMITTED':CreditStage.submitted,'APPROVED':CreditStage.approved,'AGREED':CreditStage.agreed,'REJECTED':CreditStage.rejected}.entries){expect(creditStage(null,{'status':row.key},today),row.value);}
 });
 test('zero principal does not close an active contract',(){expect(creditStage({'status':'ACTIVE','used_principal':0,'effective_maturity':'2027-01-01'},null,today),CreditStage.active);});
 test('maturity begins on the date and unresolved delinquency stays visible',(){
  expect(creditStage({'status':'ACTIVE','effective_maturity':'2026-12-27'},null,today),CreditStage.matured);
  expect(creditStage({'status':'ACTIVE','effective_maturity':'2027-01-01','delinquency':[{'resolved_at':null}]},null,today),CreditStage.overdue);
  expect(creditStage({'status':'CLOSED'},null,today),CreditStage.closed);
 });
 test('pending requests remain partitioned by verified member scope',(){storage.savePending('member-a','same-key');expect(storage.readPending('member-b'),isNull);expect(storage.readPending('member-a'),'same-key');storage.clearPending('member-a');expect(storage.readPending('member-a'),isNull);});
 testWidgets('customer details hide identifiers and internal statuses',(tester)async{
  await tester.pumpWidget(MaterialApp(home:Scaffold(body:FinanceView(value:{'contract_id':'11111111-1111-1111-1111-111111111111','transaction_id':'secret-internal-value','status':'SUCCEEDED','next_scheduled_amount':null},select:(_){ }))));
  expect(find.textContaining('11111111-'),findsNothing);expect(find.text('contract_id'),findsNothing);expect(find.text('secret-internal-value'),findsNothing);expect(find.text('SUCCEEDED'),findsNothing);expect(find.text('정상 처리'),findsOneWidget);expect(find.text('미확정 / 정보 없음'),findsOneWidget);
 });
 testWidgets('nested analysis is visible and missing score is not zero',(tester)async{await tester.pumpWidget(MaterialApp(home:Scaffold(body:SingleChildScrollView(child:FinanceView(value:{'latest_success':{'result':{'band':'INSUFFICIENT','score':null}}},select:(_){ })))));await tester.pumpAndSettle();expect(find.text('분석 이력 부족'),findsOneWidget);expect(find.text('미확정 / 정보 없음'),findsOneWidget);expect(find.text('0%'),findsNothing);});
}
