import "colors.dart";
import "font.dart";
import "ui.dart";

// 눌리는 자리 ( 화면 읽기 프로그램에도 버튼이라고 알려 준다 )
class Tap extends StatelessWidget {
  final VoidCallback? onTap;     // 눌렀을 때 할 일 , null 이면 눌리지 않는다
  final String? label;           // 글자가 없는 버튼의 이름 ( 뒤로 , 알림 )
  final Widget child;

  const Tap( { super.key, required this.onTap, this.label, required this.child } );

  @override
  Widget build( BuildContext context ) {
    return Semantics(
      button: true,
      enabled: onTap != null,
      label: label,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,     // 글자 옆 빈 곳을 눌러도 눌리게
        onTap: onTap,
        child: child,
      ),
    );
  }
}

// 화면 아래 큰 버튼
//   kind : main 분홍 , soft 연한 바탕 , line 줄만 , small 조금 낮은 분홍
//   onTap 이 null 이면 회색으로 바뀌고 눌리지 않는다
class AppButton extends StatelessWidget {
  final String text;
  final VoidCallback? onTap;
  final String kind;

  const AppButton( this.text, { super.key, required this.onTap, this.kind = "main" } );

  @override
  Widget build( BuildContext context ) {
    // 1. 기본은 분홍 버튼
    double height = 56;
    double size = 17;
    int weight = 600;
    Color back = AppColors.pink;
    Color color = AppColors.white;
    Color edge = AppColors.pink;
    // 2. 종류마다 다른 값
    if( kind == "soft" ){
      size = 16;
      back = AppColors.soft;
      color = AppColors.ink;
      edge = AppColors.soft;
    }
    if( kind == "line" ){
      height = 52;
      size = 15;
      weight = 500;
      back = AppColors.white;
      color = AppColors.ink;
      edge = AppColors.line;
    }
    if( kind == "small" ){
      height = 52;
      size = 16;
    }
    // 3. 누를 수 없으면 회색
    if( onTap == null ){
      back = AppColors.line2;
      color = AppColors.off;
      edge = AppColors.line2;
    }
    return Tap(
      onTap: onTap,
      child: Container(
        height: height,
        alignment: Alignment.center,
        decoration: BoxDecoration( color: back, border: Border.all( color: edge ) ),
        child: Text( text, style: font( size, weight: weight, color: color ), maxLines: 1 ),
      ),
    );
  }
}

// 버튼 두 개를 나란히 ( wide 가 true 이면 오른쪽을 두 배로 )
class TwoButtons extends StatelessWidget {
  final Widget left;
  final Widget right;
  final bool wide;

  const TwoButtons( { super.key, required this.left, required this.right, this.wide = false } );

  @override
  Widget build( BuildContext context ) {
    return Row(
      spacing: 10,
      children: [
        Expanded( child: left ),
        Expanded( flex: wide ? 2 : 1, child: right ),
      ],
    );
  }
}

// 글자만 있는 작은 버튼
class TextTap extends StatelessWidget {
  final String text;
  final VoidCallback? onTap;
  final double size;
  final int weight;
  final Color color;

  const TextTap( this.text, { super.key, required this.onTap, this.size = 14, this.weight = 400, this.color = AppColors.sub } );

  @override
  Widget build( BuildContext context ) {
    return Tap( onTap: onTap, child: Text( text, style: font( size, weight: weight, color: color ) ) );
  }
}
