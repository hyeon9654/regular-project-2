import "package:fink_app/api/account_api.dart";
import "package:fink_app/api/client.dart";
import "package:fink_app/data/id_check.dart";
import "package:fink_app/data/models.dart";
import "package:fink_app/data/sample.dart";
import "package:flutter_test/flutter_test.dart";

// 신분증에서 읽은 값 확인 ( M14 ) 을 화면 없이 시험한다 ( 실행 : flutter test )
//   가입한 회원과 같은 사람인지는 서버2 가 보므로 , 앱은 읽지 못한 칸만 본다
void main() {

  setUpAll( () { joinExample = true; } );          // 서버에 요청하지 않는다

  test( "주민등록증이 모두 읽혔으면 문제가 없다", () {
    final IdCard card = IdCard( type: "주민등록증", name: "홍길동", birth: "1990.05.14" );
    expect( idCheck.problems( card ), isEmpty );
  } );

  test( "운전면허증은 발급일자까지 본다", () {
    final IdCard good = IdCard( type: "운전면허증", name: "홍길동", birth: "1990.05.14", issued: "2019.07.22" );
    final IdCard noDate = IdCard( type: "운전면허증", name: "홍길동", birth: "1990.05.14" );
    expect( idCheck.problems( good ), isEmpty );
    expect( idCheck.problems( noDate ), [ "발급일자를 읽지 못했어요" ] );
  } );

  test( "이름과 생년월일을 못 읽으면 모두 알려 준다", () {
    final IdCard card = IdCard( type: "주민등록증", name: "", birth: "1990.02.30" );     // 2월 30일은 없다
    expect( idCheck.problems( card ), [ "이름을 읽지 못했어요", "생년월일을 읽지 못했어요" ] );
  } );

  test( "예시 상태에서는 고른 종류의 신분증을 읽었다고 본다", () async {
    final IdCard card = await accountApi.readIdCard( "", "DRIVER" );
    expect( card.type, "운전면허증" );
    expect( card.name, Sample.memberName );
    expect( idCheck.problems( card ), isEmpty );
  } );
}
