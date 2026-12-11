import "models.dart";

// 신분증에서 읽은 값이 비어 있지 않은지 확인한다 ( M14 )
//   가입한 회원과 같은 사람인지는 "맞아요" 를 누르면 서버1 → 서버2 가 확인한다
class IdCheck {

  // 1. 맞지 않는 것을 글로 모아 돌려준다 ( 비어 있으면 모두 맞다 )
  List<String> problems( IdCard card ) {
    final List<String> result = [ ];
    // 1-1. 이름
    if( card.name.isEmpty ){ result.add( "이름을 읽지 못했어요" ); }
    // 1-2. 생년월일 : 실제로 있는 지난 날이어야 한다
    if( !isPast( card.birth ) ){ result.add( "생년월일을 읽지 못했어요" ); }
    // 1-3. 운전면허증이면 발급일자도 있어야 한다
    if( card.type == "운전면허증" && !isPast( card.issued ) ){ result.add( "발급일자를 읽지 못했어요" ); }
    return result;
  }

  // 2. 2019.07.22 모양이고 실제로 있는 지난 날인지 ( 2월 30일처럼 없는 날이면 달이 넘어가서 달라진다 )
  bool isPast( String text ) {
    final RegExpMatch? match = RegExp( r"^(\d{4})\.(\d{2})\.(\d{2})$" ).firstMatch( text );
    if( match == null ){ return false; }
    final int year = int.parse( match.group( 1 )! );
    final int month = int.parse( match.group( 2 )! );
    final int day = int.parse( match.group( 3 )! );
    final DateTime date = DateTime( year, month, day );
    return date.month == month && date.day == day && date.isBefore( DateTime.now() );
  }
}

final IdCheck idCheck = IdCheck();
