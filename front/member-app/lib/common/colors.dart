import "ui.dart";

// 화면에서 쓰는 색 ( 원본 HTML 과 같은 값 )
//   Color( 0xFFD6006F ) : 0x 다음 FF 는 불투명 , 뒤 여섯 자리가 색 번호 #D6006F
class AppColors {

  // 1. 분홍
  static const Color pink = Color( 0xFFD6006F );         // 대표 색
  static const Color pinkDark = Color( 0xFFA8005A );
  static const Color maroon = Color( 0xFF5C0030 );
  static const Color pinkLight = Color( 0xFFFFEAF3 );
  static const Color soft = Color( 0xFFFBF4F7 );         // 연한 분홍 바탕

  // 2. 글자
  static const Color ink = Color( 0xFF111827 );          // 기본 글자
  static const Color text = Color( 0xFF374151 );         // 조금 연한 글자
  static const Color sub = Color( 0xFF4B5563 );          // 설명 글자
  static const Color off = Color( 0xFF6B7280 );          // 누를 수 없는 글자
  static const Color mute = Color( 0xFF9CA3AF );         // 가장 연한 글자

  // 3. 바탕과 줄
  static const Color white = Color( 0xFFFFFFFF );
  static const Color line = Color( 0xFFD1D5DB );         // 입력칸 줄
  static const Color line2 = Color( 0xFFE5E7EB );        // 상자 줄
  static const Color line3 = Color( 0xFFEEF0F2 );        // 목록 줄
  static const Color dark = Color( 0xFF1F2937 );         // 카메라 바탕

  // 4. 상태 ( 빨강 , 파랑 , 초록 , 주황 )
  static const Color red = Color( 0xFFB91C1C );          // 입력 오류
  static const Color redDark = Color( 0xFF991B1B );
  static const Color redLight = Color( 0xFFFEE2E2 );
  static const Color redLine = Color( 0xFFFCA5A5 );
  static const Color blue = Color( 0xFF1E40AF );
  static const Color blueLight = Color( 0xFFDBEAFE );
  static const Color green = Color( 0xFF0C6B5E );
  static const Color greenLight = Color( 0xFFE6F2EF );
  static const Color orange = Color( 0xFF9A3412 );
  static const Color orangeLight = Color( 0xFFFFEDD5 );
  static const Color orangeLine = Color( 0xFFFDBA74 );
  static const Color warn = Color( 0xFF78350F );
  static const Color warnLight = Color( 0xFFFEF3C7 );
}
