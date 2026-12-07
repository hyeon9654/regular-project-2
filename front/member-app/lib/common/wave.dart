import "ui.dart";

// 지폐 무늬 ( 물결 선 )
class Wave extends StatelessWidget {
  final Color color;

  const Wave( { super.key, required this.color } );

  @override
  Widget build( BuildContext context ) {
    return IgnorePointer(
      child: CustomPaint( size: Size.infinite, painter: WavePainter( color ) ),
    );
  }
}

// 물결 선을 그리는 클래스
class WavePainter extends CustomPainter {
  final Color color;

  WavePainter( this.color );

  @override
  void paint( Canvas canvas, Size size ) {
    // 1. 무늬는 가로 400 , 세로 168 기준이라 실제 크기에 맞게 늘린다
    canvas.clipRect( Offset.zero & size );
    canvas.scale( size.width / 400, size.height / 168 );
    // 2. 펜 준비
    final Paint pen = Paint();
    pen.style = PaintingStyle.stroke;
    pen.strokeWidth = 1;
    pen.color = color;
    // 3. 16칸마다 서로 엇갈리는 물결 두 줄
    for( double y = 8; y <= 152; y += 16 ){
      canvas.drawPath( waveLine( y, 14 ), pen );
      canvas.drawPath( waveLine( y, -14 ), pen );
    }
  }

  // 물결 한 줄 ( y : 높이 , h : 물결 크기 )
  Path waveLine( double y, double h ) {
    final Path path = Path();
    path.moveTo( 0, y );
    path.cubicTo( 50, y - h, 100, y + h, 150, y );
    path.cubicTo( 200, y - h, 250, y - h, 300, y );
    path.cubicTo( 350, y + h, 400, y + h, 450, y );
    return path;
  }

  @override
  bool shouldRepaint( WavePainter old ) {
    return old.color != color;
  }
}
