import "colors.dart";
import "font.dart";
import "frame.dart";
import "go.dart";
import "parts.dart";
import "ui.dart";
import "wave.dart";

// 결과 화면 틀 : 완료 , 실패 , 처리중
class ResultScreen extends StatelessWidget {
  final String kind;               // ok 완료 , no 실패 , go 처리중
  final String title;
  final String text;               // 제목 아래 설명 ( 없으면 빈칸 )
  final String strong;             // 설명 안에서 굵게 보일 글자 ( 금액 )
  final List<InfoRow> rows;
  final Widget footer;
  final bool canBack;              // 앞 화면으로 돌아가도 되는 화면이면 true

  const ResultScreen( {
    super.key,
    required this.kind,
    required this.title,
    this.text = "",
    this.strong = "",
    this.rows = const [ ],
    required this.footer,
    this.canBack = false,
  } );

  @override
  Widget build( BuildContext context ) {
    // 1. 종류마다 다른 색
    Color color = AppColors.pink;
    Color back = AppColors.pinkLight;
    Color wave = const Color( 0x1FD6006F );
    if( kind == "no" ){ color = AppColors.redDark; back = AppColors.redLight; wave = const Color( 0x1F991B1B ); }
    if( kind == "go" ){ color = AppColors.blue; back = AppColors.blueLight; wave = const Color( 0x1F1E40AF ); }
    // 2. 휴대폰의 뒤로 가기를 누르면 앞의 입력 화면이 아니라 홈으로 ( 같은 거래를 또 보내지 않게 )
    return PopScope<Object?>(
      canPop: canBack,
      onPopInvokedWithResult: ( didPop, result ) {
        if( !didPop ){ Go.home( context ); }
      },
      child: AppScreen(
        body: SingleChildScrollView(
          child: Stack(
            children: [
              // 3. 위 물결 무늬
              Positioned( left: 0, right: 0, top: 0, height: 176, child: Wave( color: wave ) ),
              Padding(
                padding: const EdgeInsets.fromLTRB( 20, 96, 20, 0 ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    // 4. ₩ 네모
                    Center(
                      child: ExcludeSemantics(
                        child: Container(
                          width: 72,
                          height: 72,
                          color: back,
                          alignment: Alignment.center,
                          child: Text( "₩", style: font( 36, weight: 700, color: color, line: 1 ) ),
                        ),
                      ),
                    ),
                    const SizedBox( height: 24 ),
                    // 5. 제목과 설명
                    AppText( title, style: font( 24, weight: 700, line: 1.4 ), align: TextAlign.center ),
                    if( text.isNotEmpty ) Padding( padding: const EdgeInsets.only( top: 12 ), child: textLine() ),
                    // 6. 거래 내용
                    if( rows.isNotEmpty ) Padding( padding: const EdgeInsets.only( top: 32 ), child: InfoList( rows, kind: "soft" ) ),
                  ],
                ),
              ),
            ],
          ),
        ),
        footer: AppFooter( children: [ footer ] ),
      ),
    );
  }

  // 설명 글 ( 금액만 굵게 )
  Widget textLine() {
    final TextStyle style = font( 16, color: AppColors.text, line: 1.6 );
    final int at = strong.isEmpty ? -1 : text.indexOf( strong );
    if( at < 0 ){ return AppText( text, style: style, align: TextAlign.center ); }
    // 굵은 글자 앞 , 굵은 글자 , 굵은 글자 뒤
    return Text.rich(
      TextSpan(
        style: style,
        children: [
          TextSpan( text: text.substring( 0, at ) ),
          TextSpan( text: strong, style: font( 16, weight: 600, color: AppColors.text, line: 1.6, digit: true ) ),
          TextSpan( text: text.substring( at + strong.length ) ),
        ],
      ),
      textAlign: TextAlign.center,
    );
  }
}
