import "../data/sample.dart";
import "client.dart";
import "../data/session.dart";

// 내 정보 ( 서버1 MyInfoResponse 와 칸이 같다 )
class MyInfo {
  final String memberNo;     // 회원 코드 M-20261211-1234
  final String name;         // 이름 ( 바꿀 수 없다 )
  final String phone;        // 연락처 01012345678
  final String email;        // 이메일 ( 없으면 빈칸 )
  final String address;      // 주소

  MyInfo( { required this.memberNo, required this.name, required this.phone, required this.email, required this.address } );

  // 서버가 준 값 → MyInfo ( email 이 null 이면 빈칸 )
  factory MyInfo.from( dynamic data ) {
    return MyInfo(
      memberNo: ( data["memberNo"] ?? "" ).toString(),
      name: ( data["name"] ?? "" ).toString(),
      phone: ( data["phone"] ?? "" ).toString(),
      email: ( data["email"] ?? "" ).toString(),
      address: ( data["address"] ?? "" ).toString(),
    );
  }
}

// 내 정보 보기 , 이메일 · 주소 바꾸기
class MemberApi {
  final Client connection;
  MemberApi({Client? connection}) : connection = connection ?? client;

  // 예시 상태에서 바뀐 값을 기억해 두는 곳 ( 화면 시험용 )
  MyInfo example = MyInfo( memberNo: "M-20261126-0001", name: Sample.memberName, phone: Sample.phone, email: "", address: "서울 중구 세종대로 110" );

  // 1. 내 정보 보기 : GET /api/customer/me → 200 { memberNo , name , phone , email , address }
  //    서버1 이 Redis 큐로 서버2 원장의 최신 판을 묻는다
  //    오류 : MEMBER_NOT_FOUND ( 404 ) , MEMBER_LEFT ( 409 탈퇴함 ) , LEDGER_DOWN ( 503 , 5초 안에 답 없음 )
  Future<MyInfo> readMyInfo() async {
    if( joinExample ){ return example; }
    final epoch = Session.authEpoch;
    final dynamic data = await connection.get( "/api/customer/me" );
    if (epoch != Session.authEpoch) throw ApiError('SESSION_CHANGED', '인증 상태가 변경되었습니다');
    if (data is! Map || data['name'] is! String || (data['name'] as String).trim().isEmpty) {
      throw ApiError('INVALID_RESPONSE', '회원 정보를 확인할 수 없습니다');
    }
    final info = MyInfo.from(data);
    Session.memberName = info.name;
    return info;
  }

  // 2. 이메일 · 주소 바꾸기 : PUT /api/customer/me { pin , email , address } → 200 바뀐 내 정보
  //    이메일은 빈칸이면 null 로 보낸다 ( 서버는 null 을 "이메일 없음" 으로 본다 ) , 주소는 꼭 있어야 한다
  //    바뀐 게 없으면 서버가 새 판을 만들지 않고 그대로 200 을 준다
  //    오류 : PIN_MISMATCH ( 401 ) , PIN_LOCKED ( 423 ) , INVALID_INPUT ( 400 ) , MEMBER_LEFT , LEDGER_DOWN
  Future<MyInfo> changeMyInfo( String pin, String email, String address ) async {
    if( joinExample ){
      example = MyInfo( memberNo: example.memberNo, name: example.name, phone: example.phone, email: email, address: address );
      return example;
    }
    final dynamic data = await client.put( "/api/customer/me", {
      "pin": pin,
      "email": email.isEmpty ? null : email,
      "address": address,
    } );
    return MyInfo.from( data );
  }
}

final MemberApi memberApi = MemberApi();
