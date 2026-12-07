import "package:flutter/services.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/result.dart";
import "../../common/ui.dart";

// M18 계좌 개설 8/8 개설 완료
class OpenDoneScreen extends StatelessWidget {
  final String no;       // 새 계좌번호

  const OpenDoneScreen( { super.key, required this.no } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "ok",
      title: "통장이 만들어졌어요",
      rows: [
        InfoRow( "계좌번호", no, child: copyLine() ),
        InfoRow( "잔액", "0원" ),
      ],
      footer: AppButton( "홈으로", onTap: () { Go.home( context ); } ),
    );
  }

  // 계좌번호와 복사 버튼
  Widget copyLine() {
    return Row(
      mainAxisAlignment: MainAxisAlignment.end,
      spacing: 10,
      children: [
        Flexible( child: Text( no, style: font( 14, weight: 500, digit: true ), textAlign: TextAlign.right ) ),
        Tap(
          onTap: () { Clipboard.setData( ClipboardData( text: no ) ); },      // 휴대폰에 복사
          child: Container(
            color: AppColors.white,
            padding: const EdgeInsets.symmetric( horizontal: 8, vertical: 3 ),
            child: Text( "복사", style: font( 12, weight: 600, color: AppColors.pinkDark ) ),
          ),
        ),
      ],
    );
  }
}
