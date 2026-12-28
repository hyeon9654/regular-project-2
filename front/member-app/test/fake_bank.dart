import "dart:convert";
import "package:fink_app/api/account_api.dart";
import "package:fink_app/api/client.dart";
import "package:fink_app/api/transfer_api.dart";
import "package:fink_app/data/sample.dart";
import "package:http/http.dart" as http;
import "package:http/testing.dart";
import "transfer_recovery_test.dart" show isolatedApi, receiptJson, transferJson;

// 화면 시험에서 서버1 대신 답하는 가짜 은행 ( 실제 서버에는 요청하지 않는다 )
//   앱은 기본이 실제 자료( 서버1 조회 )라서 , 화면 시험도 서버1 과 같은 모양의 답을 받아야 계좌가 보인다
//   예시 방식( flutter test --dart-define=IS_EXAMPLE=true )에서는 null 을 넘겨 앱 안 예시 값을 그대로 쓴다
class FakeBank {

  static const String password = "2580";                                     // 맞는 계좌 비밀번호
  static const String approval = "0123456789abcdef0123456789abcdef";         // 발급받았다고 보는 입금 승인번호

  // 내 통장 목록 ( 서버1 이 주는 모양 )
  final List<Map<String, Object?>> accounts = [
    { "accountId": 1, "accountNo": Sample.a1 },
    { "accountId": 2, "accountNo": Sample.a2 },
  ];
  final List<Map<String, dynamic>> sent = [ ];                               // 받은 거래 요청 ( 비밀번호가 맞은 것만 )

  late final AccountApi server = AccountApi( useServer: true, connection: Client( url: "http://127.0.0.1:19402", transport: MockClient( answer ) ) );
  late final TransferApi transfers = isolatedApi( answer, queries: server );

  // 화면에 넘길 값 : 예시 방식이면 null
  AccountApi? get queries => isExample ? null : server;
  TransferApi? get api => isExample ? null : transfers;
  String? get depositReference => isExample ? null : approval;

  // 서버1 대신 답하기
  Future<http.Response> answer( http.Request request ) async {
    final String path = request.url.path;
    final Map<String, dynamic> body = request.body.isEmpty ? { } : jsonDecode( request.body ) as Map<String, dynamic>;
    // 1. 회원과 통장
    if( path == "/api/customer/me" ){ return transferJson( { "name": Sample.memberName } ); }
    if( path == "/api/customer/accounts" && request.method == "GET" ){ return transferJson( accounts ); }
    if( path == "/api/customer/accounts" ){
      final String no = "110-702-${ 118250 + accounts.length + 1 }";
      accounts.add( { "accountId": accounts.length + 1, "accountNo": no } );
      return transferJson( { "accountNo": no, "balance": 0 }, 201 );
    }
    // 2. 잔액과 거래 내역 ( 거래가 없는 새 통장 : 사본이 없고 원장 잔액은 0원 )
    if( path.endsWith( "/balance/copy" ) ){ return transferJson( { "code": "LEDGER_COPY_NOT_FOUND", "message": "사본이 없습니다" }, 404 ); }
    if( path.endsWith( "/balance" ) ){
      return transferJson( { "accountId": int.parse( request.url.pathSegments[ request.url.pathSegments.length - 2 ] ), "balanceAfter": 0, "entryId": null } );
    }
    if( path.endsWith( "/history" ) ){ return transferJson( [ ] ); }
    // 3. 받는 계좌 : 가진 통장이 아니면 없는 계좌
    if( path.endsWith( "/recipients/recent" ) ){ return transferJson( [ ] ); }
    if( path.endsWith( "/recipients/lookup" ) ){ return transferJson( { "code": "RESOURCE_NOT_FOUND", "message": "계좌를 찾을 수 없습니다" }, 404 ); }
    // 4. 입금 , 출금 , 이체 : 비밀번호가 틀리면 서버1 과 같은 403
    if( path.endsWith( "/preflight" ) ){ return transferJson( { "requestNo": body["requestNo"], "ready": true } ); }
    if( path == "/api/customer/transfers" && request.method == "POST" ){
      if( body["accountPassword"] != password ){
        return transferJson( { "code": "ACCOUNT_PASSWORD_MISMATCH", "message": "계좌 비밀번호가 맞지 않습니다" }, 403 );
      }
      sent.add( body );
      return transferJson( receiptJson( body["requestNo"] as String, "완료" ) );
    }
    return transferJson( { "code": "RESOURCE_NOT_FOUND", "message": "시험에 없는 주소 $path" }, 404 );
  }
}
