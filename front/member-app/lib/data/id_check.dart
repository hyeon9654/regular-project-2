import "models.dart";

// 신분증에서 읽은 값이 맞는지 확인한다 ( M14 )
class IdCheck {

  // 1. 맞지 않는 것을 글로 모아 돌려준다 ( 비어 있으면 모두 맞다 )
  List<String> problems( IdCard card, OpenForm form ) {
    final List<String> result = [ ];
    // 1-1. 이름 : 정보 확인에서 적은 이름과 같아야 한다 ( 띄어쓰기는 빼고 비교 )
    if( card.name.isEmpty ){
      result.add( "이름을 읽지 못했어요" );
    } else if( card.name.replaceAll( " ", "" ) != form.name.replaceAll( " ", "" ) ){
      result.add( "신분증의 이름이 입력한 이름과 달라요" );
    }
    // 1-2. 주민등록번호 : 앞 6자리와 뒷자리 첫 숫자로 만든 날이 생년월일과 같아야 한다
    final String birth = birthOf( card.rrn );
    if( birth.isEmpty ){
      result.add( "주민등록번호를 읽지 못했어요" );
    } else if( birth != card.birth ){
      result.add( "주민등록번호와 생년월일이 맞지 않아요" );
    }
    // 1-3. 운전면허증이면 발급일자도 있어야 한다
    if( card.type == "운전면허증" && !isPast( card.issued ) ){
      result.add( "발급일자를 읽지 못했어요" );
    }
    // 1-4. 서버1 이 가입 정보와 다르다고 했을 때
    if( !card.same ){
      result.add( "가입할 때 적은 정보와 달라요" );
    }
    return result;
  }

  // 2. 주민등록번호로 생년월일 만들기 ( 900514-1 → 1990.05.14 , 만들 수 없으면 빈칸 )
  //    뒷자리 첫 숫자가 1 2 5 6 이면 1900년대 , 3 4 7 8 이면 2000년대
  String birthOf( String rrn ) {
    final RegExpMatch? match = RegExp( r"^(\d{2})(\d{2})(\d{2})-([1-8])" ).firstMatch( rrn );
    if( match == null ){ return ""; }
    final String century = "1256".contains( match.group( 4 )! ) ? "19" : "20";
    final String text = "$century${match.group( 1 )}.${match.group( 2 )}.${match.group( 3 )}";
    return isPast( text ) ? text : "";
  }

  // 3. 2019.07.22 모양이고 실제로 있는 지난 날인지 ( 2월 30일처럼 없는 날이면 달이 넘어가서 달라진다 )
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
