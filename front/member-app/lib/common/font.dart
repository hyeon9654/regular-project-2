import "colors.dart";
import "ui.dart";

// 글자 굵기 번호를 Flutter 값으로 바꾸는 표
const Map<int, FontWeight> weights = {
  400: FontWeight.w400,
  500: FontWeight.w500,
  600: FontWeight.w600,
  700: FontWeight.w700,
};

// 1. 글자 모양 만들기
//   size : 크기 , weight : 굵기 , color : 색
//   line : 줄 높이 ( 적지 않으면 크기의 1.5배 , 원본 글꼴의 기본 높이와 같다 )
//   digit : true 이면 숫자마다 폭을 같게 ( 금액 , 계좌번호 )
TextStyle font( double size, { int weight = 400, Color color = AppColors.ink, double? line, bool digit = false } ) {
  return TextStyle(
    fontSize: size,
    fontWeight: weights[weight],
    color: color,
    height: line ?? ( size * 1.5 ).floorToDouble() / size,
    leadingDistribution: TextLeadingDistribution.even,     // 줄 높이를 글자 위아래에 똑같이 나눈다
    letterSpacing: 0,
    fontFeatures: digit ? const [ FontFeature.tabularFigures() ] : null,
  );
}

// 2. 낱말 가운데에서 줄이 바뀌지 않게 글자 사이에 보이지 않는 이음 글자를 넣는다
String keepWord( String text ) {
  return text.replaceAllMapped( RegExp( r"(\S)(?=\S)" ), ( match ) { return "${match[1]}\u200D"; } );
}

// 3. 여러 줄이 될 수 있는 글 ( 화면 읽기 프로그램은 원래 글을 읽는다 )
class AppText extends StatelessWidget {
  final String text;
  final TextStyle style;
  final TextAlign align;

  const AppText( this.text, { super.key, required this.style, this.align = TextAlign.start } );

  @override
  Widget build( BuildContext context ) {
    return Text( keepWord( text ), style: style, textAlign: align, semanticsLabel: text );
  }
}

// 4. 자주 쓰는 글 모양

// 화면 맨 위 질문
Widget question( String text, { TextAlign align = TextAlign.start, bool digit = false } ) {
  return AppText( text, style: font( 22, weight: 600, line: 1.4, digit: digit ), align: align );
}

// 질문 아래 설명
Widget subText( String text, { TextAlign align = TextAlign.start, Color color = AppColors.sub } ) {
  return AppText( text, style: font( 14, line: 1.6, color: color ), align: align );
}

// 작은 안내
Widget noteText( String text, { TextAlign align = TextAlign.start } ) {
  return AppText( text, style: font( 13, line: 1.6, color: AppColors.sub ), align: align );
}

// 오류
Widget errorText( String text, { TextAlign align = TextAlign.start } ) {
  return AppText( text, style: font( 13, weight: 500, color: AppColors.red ), align: align );
}
