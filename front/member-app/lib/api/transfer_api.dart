import "dart:math";
import "../common/format.dart";
import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";

// 입금 , 출금 , 이체 요청
class TransferApi {

  // 1. 요청번호 만들기 ( 앱이 만들고 , 같은 거래를 다시 확인할 때도 같은 번호를 쓴다 , 30자 이하 )
  //    모양 : RQ-날짜-시각과 천분의 일 초 , 뒤에 아무 숫자 세 자리
  String makeRequestNo() {
    final DateTime now = DateTime.now();
    final String day = dayText( Session.now() ).replaceAll( ".", "" );
    final String time = "${two( now.hour )}${two( now.minute )}${two( now.second )}${now.millisecond.toString().padLeft( 3, "0" )}";
    final String last = Random().nextInt( 1000 ).toString().padLeft( 3, "0" );
    return "RQ-$day-$time$last";
  }

  // 2. 보내기 : POST /api/customer/transfers
  //    type : 입금 , 출금 , 이체
  Future<Deal> send( { required Account account, required String type, required int amount, Receiver? to } ) async {
    if (account.readOnly || serverReads) {
      throw ApiError("READ_ONLY", "조회 전용입니다. 실제 금융 거래는 아직 연결하지 않았습니다");
    }
    // 2-1. 답을 못 받아도 보여 줄 수 있게 거래를 먼저 만들어 둔다
    final Deal deal = Deal(
      accountNo: account.no,
      type: type == "이체" ? "이체출금" : type,
      name: dealName( type, to ),
      otherNo: to == null ? "" : to.no,
      amount: type == "입금" ? amount : -amount,
      status: "처리중",
      requestNo: makeRequestNo(),
      at: Session.now(),
    );
    // 2-2. 예시 : 서버 대신 처리
    if( isExample ){
      final Deal result = Sample.send( deal, account );
      Session.frozen = Sample.accounts[0].frozen;
      return result;
    }
    // 2-3. 서버1 에 보내기 ( 받으면 처리중 , 결과는 check 로 다시 묻는다 )
    final Map<String, dynamic> body = {
      "requestNo": deal.requestNo,
      "accountId": account.id,
      "requestType": type,
      "amount": amount,
    };
    if( to != null ){ body["toAccountNo"] = to.no; }
    try {
      final dynamic data = await client.post( "/api/customer/transfers", body );
      return deal.copy( status: data["status"] );
    } on ApiError catch( e ) {
      // 답이 없으면 처리됐는지 모르니 처리중으로 두고 , 서버가 거절한 것이면 이유를 남긴다
      if( e.code == "NO_ANSWER" ){ return deal; }
      return deal.copy( status: "거절", reason: e.message );
    }
  }

  // 3. 상태 다시 확인 ( M40 ) : GET /api/customer/transfers/요청번호
  Future<Deal> check( Deal deal ) async {
    if( isExample ){ return deal; }
    try {
      final dynamic data = await client.get( "/api/customer/transfers/${deal.requestNo}" );
      return deal.copy( status: data["status"], txNo: data["resultTxNo"] ?? "" );
    } on ApiError {
      return deal;
    }
  }

  // 거래 내역에 보일 이름
  String dealName( String type, Receiver? to ) {
    if( to != null ){ return to.name; }
    return type == "출금" ? "앱 출금" : type;
  }
}

final TransferApi transferApi = TransferApi();
