import "package:fink_app/api/account_api.dart";
import "package:fink_app/data/id_check.dart";
import "package:fink_app/data/models.dart";
import "package:flutter_test/flutter_test.dart";

// 신분증에서 읽은 값 확인 ( M14 ) 을 화면 없이 시험한다 ( 실행 : flutter test )
void main() {

  // 정보 확인에서 홍길동을 적었다고 본다
  final OpenForm form = OpenForm();
  form.name = "홍길동";

  test( "주민등록번호로 생년월일 만들기", () {
    expect( idCheck.birthOf( "900514-1******" ), "1990.05.14" );
    expect( idCheck.birthOf( "050301-4******" ), "2005.03.01" );
    expect( idCheck.birthOf( "900230-1******" ), "" );          // 2월 30일은 없다
    expect( idCheck.birthOf( "901314-2******" ), "" );          // 13월은 없다
    expect( idCheck.birthOf( "900514-9******" ), "" );          // 뒷자리 첫 숫자는 1 ~ 8
    expect( idCheck.birthOf( "" ), "" );
  } );

  test( "주민등록증이 모두 맞으면 문제가 없다", () {
    final IdCard card = IdCard( type: "주민등록증", name: "홍 길동", birth: "1990.05.14", rrn: "900514-1******" );
    expect( idCheck.problems( card, form ), isEmpty );
  } );

  test( "운전면허증은 발급일자까지 본다", () {
    final IdCard good = IdCard( type: "운전면허증", name: "홍길동", birth: "1990.05.14", rrn: "900514-1******", issued: "2019.07.22" );
    final IdCard noDate = IdCard( type: "운전면허증", name: "홍길동", birth: "1990.05.14", rrn: "900514-1******" );
    expect( idCheck.problems( good, form ), isEmpty );
    expect( idCheck.problems( noDate, form ), [ "발급일자를 읽지 못했어요" ] );
  } );

  test( "이름 , 주민등록번호 , 가입 정보가 다르면 모두 알려 준다", () {
    final IdCard card = IdCard( type: "주민등록증", name: "홍길순", birth: "1990.05.14", rrn: "910514-2******", same: false );
    expect( idCheck.problems( card, form ), [ "신분증의 이름이 입력한 이름과 달라요", "주민등록번호와 생년월일이 맞지 않아요", "가입할 때 적은 정보와 달라요" ] );
  } );

  test( "예시 상태에서는 정보 확인에 적은 이름의 신분증을 읽었다고 본다", () async {
    final OpenForm other = OpenForm();
    other.name = "김철수";
    await accountApi.checkMember( other.name, "01012345678" );
    final IdCard card = await accountApi.readIdCard( "" );
    expect( card.name, "김철수" );
    expect( idCheck.problems( card, other ), isEmpty );
  } );
}
