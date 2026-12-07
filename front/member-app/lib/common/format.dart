// 금액 , 날짜 , 전화번호를 화면에 보일 글자로 바꾸는 함수 모음

// 1. 금액

// 1284500 → 1,284,500
String comma( int money ) {
  final String text = money.abs().toString();
  String result = "";
  for( int i = 0; i < text.length; i++ ){
    // 뒤에서부터 세 자리마다 쉼표
    if( i > 0 && ( text.length - i ) % 3 == 0 ){ result += ","; }
    result += text[i];
  }
  return money < 0 ? "-$result" : result;
}

// 1284500 → 1,284,500원
String won( int money ) {
  return "${comma( money )}원";
}

// 들어온 돈에는 + 를 붙인다 : +300,000원 , -100,000원
String signed( int money ) {
  return money > 0 ? "+${won( money )}" : won( money );
}

// 1500000 → 백오십만
String korean( int money ) {
  const List<String> digits = [ "", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구" ];
  const List<String> small = [ "", "십", "백", "천" ];
  const List<String> big = [ "", "만", "억", "조" ];
  String result = "";
  int rest = money;
  int group = 0;
  while( rest > 0 ){
    // 1-1. 뒤에서부터 네 자리씩 자른다
    int part = rest % 10000;
    String word = "";
    for( int i = 0; i < 4; i++ ){
      final int d = part % 10;
      part = part ~/ 10;
      if( d == 0 ){ continue; }
      // 십 , 백 , 천 앞의 일은 읽지 않는다
      word = ( d == 1 && i > 0 ? "" : digits[d] ) + small[i] + word;
    }
    // 1-2. 만 앞의 일도 읽지 않는다
    if( word.isNotEmpty ){
      if( group == 1 && word == "일" ){ word = ""; }
      result = word + big[group] + result;
    }
    rest = rest ~/ 10000;
    group++;
  }
  return result;
}

// 2. 날짜

// 5 → 05
String two( int number ) {
  return number.toString().padLeft( 2, "0" );
}

// 2026.11.26
String dayText( DateTime date ) {
  return "${date.year}.${two( date.month )}.${two( date.day )}";
}

// 09:40
String timeText( DateTime date ) {
  return "${two( date.hour )}:${two( date.minute )}";
}

// 2026.11.26 09:40
String fullText( DateTime date ) {
  return "${dayText( date )} ${timeText( date )}";
}

// 11.26 09:40
String shortText( DateTime date ) {
  return "${two( date.month )}.${two( date.day )} ${timeText( date )}";
}

// 남은 시간 : 179초 → 2:59
String leftText( int second ) {
  return "${second ~/ 60}:${two( second % 60 )}";
}

// 기한까지 남은 날 : D-7
String dDay( DateTime deadline, DateTime today ) {
  final DateTime a = DateTime( today.year, today.month, today.day );
  final DateTime b = DateTime( deadline.year, deadline.month, deadline.day );
  final int left = b.difference( a ).inDays;
  if( left < 0 ){ return "기한 지남"; }
  return left == 0 ? "D-DAY" : "D-$left";
}

// 3. 전화번호

// 01012345678 → 010-1234-5678
String phoneText( String phone ) {
  if( phone.length < 10 ){ return phone; }
  final int end = phone.length - 4;
  return "${phone.substring( 0, 3 )}-${phone.substring( 3, end )}-${phone.substring( end )}";
}
