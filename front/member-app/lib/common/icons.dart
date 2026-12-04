import "colors.dart";
import "ui.dart";

// 원본 HTML 의 선 그림을 그대로 그린 아이콘
//   name : back bell home list swap doc file lock warn del down refresh
class AppIcon extends StatelessWidget {
  final String name;
  final double size;
  final double stroke;     // 선 굵기
  final Color color;

  const AppIcon( this.name, { super.key, this.size = 22, this.stroke = 1.8, this.color = AppColors.ink } );

  @override
  Widget build( BuildContext context ) {
    return CustomPaint( size: Size( size, size ), painter: IconPainter( name, stroke, color ) );
  }
}

// 아이콘을 그리는 클래스
class IconPainter extends CustomPainter {
  final String name;
  final double stroke;
  final Color color;

  IconPainter( this.name, this.stroke, this.color );

  @override
  void paint( Canvas canvas, Size size ) {
    // 1. 그림은 가로세로 24칸 기준이라 실제 크기에 맞춘다
    canvas.scale( size.width / 24, size.height / 24 );
    // 2. 펜 준비
    final Paint pen = Paint();
    pen.style = PaintingStyle.stroke;
    pen.strokeWidth = stroke;
    pen.strokeCap = StrokeCap.round;
    pen.strokeJoin = StrokeJoin.round;
    pen.color = color;
    // 3. 선 그리기
    canvas.drawPath( iconPath( name ), pen );
  }

  @override
  bool shouldRepaint( IconPainter old ) {
    return old.name != name || old.color != color || old.stroke != stroke;
  }
}

// 점을 차례로 이어 선 하나를 만든다
void drawLine( Path path, List<List<double>> points ) {
  path.moveTo( points[0][0], points[0][1] );
  for( int i = 1; i < points.length; i++ ){
    path.lineTo( points[i][0], points[i][1] );
  }
}

// 이름에 맞는 선 만들기
Path iconPath( String name ) {
  final Path path = Path();
  switch( name ){

    case "back":       // 뒤로
      drawLine( path, [ [ 15, 5 ], [ 8, 12 ], [ 15, 19 ] ] );
      break;

    case "bell":       // 알림
      path.moveTo( 6, 9 );
      path.arcToPoint( const Offset( 18, 9 ), radius: const Radius.circular( 6 ) );
      path.cubicTo( 18, 15, 20.5, 16.5, 20.5, 16.5 );
      path.lineTo( 3.5, 16.5 );
      path.cubicTo( 3.5, 16.5, 6, 15, 6, 9 );
      path.close();
      path.moveTo( 10, 20 );
      path.arcToPoint( const Offset( 14, 20 ), radius: const Radius.circular( 2 ), clockwise: false );
      break;

    case "home":       // 홈
      drawLine( path, [ [ 4, 10.5 ], [ 12, 4 ], [ 20, 10.5 ], [ 20, 20 ], [ 14.5, 20 ], [ 14.5, 14 ], [ 9.5, 14 ], [ 9.5, 20 ], [ 4, 20 ] ] );
      path.close();
      break;

    case "list":       // 거래내역
      drawLine( path, [ [ 8, 6 ], [ 20, 6 ] ] );
      drawLine( path, [ [ 8, 12 ], [ 20, 12 ] ] );
      drawLine( path, [ [ 8, 18 ], [ 20, 18 ] ] );
      drawLine( path, [ [ 4, 6 ], [ 4.01, 6 ] ] );
      drawLine( path, [ [ 4, 12 ], [ 4.01, 12 ] ] );
      drawLine( path, [ [ 4, 18 ], [ 4.01, 18 ] ] );
      break;

    case "swap":       // 이체
      drawLine( path, [ [ 4, 8 ], [ 18, 8 ], [ 14, 4 ] ] );
      drawLine( path, [ [ 20, 16 ], [ 6, 16 ], [ 10, 20 ] ] );
      break;

    case "doc":        // 서류
      drawLine( path, [ [ 7, 3 ], [ 14, 3 ], [ 19, 8 ], [ 19, 21 ], [ 7, 21 ] ] );
      path.close();
      drawLine( path, [ [ 14, 3 ], [ 14, 8 ], [ 19, 8 ] ] );
      drawLine( path, [ [ 10, 13 ], [ 16, 13 ] ] );
      drawLine( path, [ [ 10, 17 ], [ 16, 17 ] ] );
      break;

    case "file":       // 첨부한 파일
      drawLine( path, [ [ 7, 3 ], [ 14, 3 ], [ 19, 8 ], [ 19, 21 ], [ 7, 21 ] ] );
      path.close();
      drawLine( path, [ [ 14, 3 ], [ 14, 8 ], [ 19, 8 ] ] );
      break;

    case "lock":       // 잠김
      drawLine( path, [ [ 5, 11 ], [ 19, 11 ], [ 19, 21 ], [ 5, 21 ] ] );
      path.close();
      path.moveTo( 8, 11 );
      path.lineTo( 8, 8 );
      path.arcToPoint( const Offset( 16, 8 ), radius: const Radius.circular( 4 ) );
      path.lineTo( 16, 11 );
      break;

    case "warn":       // 주의
      drawLine( path, [ [ 12, 3 ], [ 21.5, 20 ], [ 2.5, 20 ] ] );
      path.close();
      drawLine( path, [ [ 12, 10 ], [ 12, 14 ] ] );
      drawLine( path, [ [ 12, 17 ], [ 12.01, 17 ] ] );
      break;

    case "del":        // 지우기
      path.moveTo( 9, 5 );
      path.lineTo( 20, 5 );
      path.arcToPoint( const Offset( 21, 6 ), radius: const Radius.circular( 1 ) );
      path.lineTo( 21, 18 );
      path.arcToPoint( const Offset( 20, 19 ), radius: const Radius.circular( 1 ) );
      path.lineTo( 9, 19 );
      path.lineTo( 3, 12 );
      path.close();
      drawLine( path, [ [ 12, 9.5 ], [ 17, 14.5 ] ] );
      drawLine( path, [ [ 17, 9.5 ], [ 12, 14.5 ] ] );
      break;

    case "down":       // 고르기
      drawLine( path, [ [ 6, 9 ], [ 12, 15 ], [ 18, 9 ] ] );
      break;

    case "refresh":    // 새로 고침
      path.moveTo( 20, 11 );
      path.arcToPoint( const Offset( 17.7, 16.7 ), radius: const Radius.circular( 8 ), largeArc: true, clockwise: false );
      drawLine( path, [ [ 20, 4 ], [ 20, 11 ], [ 13, 11 ] ] );
      break;
  }
  return path;
}
