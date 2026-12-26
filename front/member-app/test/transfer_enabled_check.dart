// Run explicitly with IS_EXAMPLE=false, SERVER_READS=true, SERVER_TRANSFERS=true.
// Mock transport only: this validates production client routing, not a real ledger/FDS approval.
import 'dart:convert';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/testing.dart';
import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/transfer_api.dart';
import 'package:fink_app/data/session.dart';
import 'transfer_recovery_test.dart' show testCustomerToken,transferJson,receiptJson,readReceipt;

void main(){
 setUp(()=>Session.accessToken=testCustomerToken());
 tearDown(Session.clear);
 test('explicit real-service flags enable protected client only',(){
  expect(isExample,isFalse);expect(serverReads,isTrue);expect(serverTransfers,isTrue);
  expect(TransferApi(connection:Client(url:'https://fixture.invalid'),enableWrites:serverTransfers).writesAllowed,isTrue);
  expect(TransferApi(connection:Client(url:'http://fixture.invalid'),enableWrites:serverTransfers).writesAllowed,isFalse);
 });
 for(final type in ['입금','출금','이체']){
  test('$type routes actual account ID and retains original result key',()async{
   final posts=<Map<String,dynamic>>[];final paths=<String>[];late TransferAttempt original;
   final connection=Client(url:'https://fixture.invalid',transport:MockClient((request)async{
    paths.add(request.url.path);
    if(request.url.path.endsWith('/preflight'))return transferJson({'requestNo':original.requestNo,'ready':true});
    if(request.method=='GET')return transferJson(readReceipt(original.original!,'완료'));
    posts.add(jsonDecode(request.body) as Map<String,dynamic>);
    return transferJson(receiptJson(original.requestNo,'완료'));
   }));
   final api=TransferApi(connection:connection,store:MemoryTransferRecoveryStore(),enableWrites:serverTransfers);
   original=await api.prepare(accountId:123,requestType:type,amount:'100',toAccountNo:type=='이체'?'110-456':null,depositReference:type=='입금'?'0123456789abcdef0123456789abcdef':null);
   if(type=='이체')await api.preflight(original);
   final result=await api.submit(original,accountPassword:'1234');expect(result.status,'완료');
   expect(posts.single['accountId'],123);expect(posts.single['requestNo'],original.requestNo);expect(posts.single['requestType'],type);
   if(type=='입금')expect(posts.single['depositReference'],original.original!.depositReference);
   final restored=await api.lookup(original.requestNo,accountId:123);expect(restored.status,'완료');expect(posts.length,1);
   if(type=='이체')expect(paths,contains('/api/customer/transfers/preflight'));
  });
 }
}
