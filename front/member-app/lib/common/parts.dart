import "../data/models.dart";
import "buttons.dart";
import "colors.dart";
import "font.dart";
import "format.dart";
import "icons.dart";
import "ui.dart";
import "wave.dart";

// 상태 표시 ( kind : gr 초록 , or 주황 , bl 파랑 , rd 빨강 , pk 분홍 )
class AppTag extends StatelessWidget {
  final String text;
  final String kind;

  const AppTag( this.text, this.kind, { super.key } );

  // 상태 글자에 맞는 색으로 만들기
  AppTag.state( this.text, { super.key } ) : kind = tagKind( text );

  @override
  Widget build( BuildContext context ) {
    // 1. 글자 색과 바탕 색
    Color color = AppColors.pinkDark;
    Color back = AppColors.soft;
    if( kind == "gr" ){ color = AppColors.green; back = AppColors.greenLight; }
    if( kind == "or" ){ color = AppColors.orange; back = AppColors.orangeLight; }
    if( kind == "bl" ){ color = AppColors.blue; back = AppColors.blueLight; }
    if( kind == "rd" ){ color = AppColors.redDark; back = AppColors.redLight; }
    // 2. 작은 네모
    return Container(
      color: back,
      padding: const EdgeInsets.symmetric( horizontal: 8, vertical: 3 ),
      child: Text( text, style: font( 12, weight: 600, color: color ), maxLines: 1 ),
    );
  }
}

// 상태 글자마다 쓰는 색
String tagKind( String text ) {
  if( text == "완료" || text == "정상" || text == "가능" ){ return "gr"; }
  if( text == "처리중" ){ return "bl"; }
  return "rd";       // 거절 , 동결 , 제한 , 거부
}

// 이름과 값 한 줄 ( child 를 넣으면 글자 대신 보여 준다 )
class InfoRow {
  final String label;
  final String value;
  final Widget? child;

  InfoRow( this.label, this.value, { this.child } );
}

// 이름과 값 목록
//   kind : line 윗줄과 아랫줄 , soft 연한 바탕 상자
class InfoList extends StatelessWidget {
  final List<InfoRow> rows;
  final String kind;

  const InfoList( this.rows, { super.key, this.kind = "line" } );

  @override
  Widget build( BuildContext context ) {
    final bool box = kind == "soft";
    return Container(
      padding: box ? const EdgeInsets.symmetric( horizontal: 16, vertical: 6 ) : EdgeInsets.zero,
      decoration: BoxDecoration(
        color: box ? AppColors.soft : null,
        border: box ? null : const Border( top: BorderSide( color: AppColors.line2 ) ),
      ),
      child: Column(
        children: [ for( final InfoRow row in rows ) infoLine( row, box ) ],
      ),
    );
  }

  // 한 줄
  Widget infoLine( InfoRow row, bool box ) {
    final double size = box ? 14 : 15;
    double space = box ? 10 : 12;
    if( row.child is AppTag ){ space -= box ? 1.5 : 1; }       // 상태 표시가 글자보다 높은 만큼 줄여 다른 줄과 높이를 맞춘다
    return Container(
      padding: EdgeInsets.symmetric( vertical: space ),
      decoration: BoxDecoration(
        border: box ? null : const Border( bottom: BorderSide( color: AppColors.line3 ) ),
      ),
      child: Row(
        spacing: 12,
        children: [
          Text( row.label, style: font( size, color: AppColors.sub ) ),
          Expanded(
            child: Align(
              alignment: Alignment.centerRight,
              child: row.child ?? AppText( row.value, style: font( size, weight: 500, digit: true ), align: TextAlign.right ),
            ),
          ),
        ],
      ),
    );
  }
}

// 작은 이름과 값 한 줄 ( 출금 가능 잔액 )
class SmallInfo extends StatelessWidget {
  final String label;
  final String value;

  const SmallInfo( this.label, this.value, { super.key } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      constraints: const BoxConstraints( minHeight: 36 ),
      padding: const EdgeInsets.symmetric( horizontal: 4 ),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Text( label, style: font( 14, color: AppColors.sub ) ),
          Text( value, style: font( 14, weight: 500, digit: true ) ),
        ],
      ),
    );
  }
}

// 흰 상자
class WhiteBox extends StatelessWidget {
  final EdgeInsets padding;
  final Widget child;

  const WhiteBox( { super.key, this.padding = const EdgeInsets.symmetric( horizontal: 16, vertical: 14 ), required this.child } );

  @override
  Widget build( BuildContext context ) {
    return Container( color: AppColors.white, padding: padding, child: child );
  }
}

// 통장 카드 : 분홍 바탕 , 지폐 무늬 , 큰 ₩ , 잔액 , 입금·출금·이체 버튼
class WalletCard extends StatelessWidget {
  final Account account;
  final DateTime? at;                  // 잔액 기준 시각
  final VoidCallback onRefresh;
  final VoidCallback onDeposit;
  final VoidCallback onWithdraw;
  final VoidCallback onTransfer;

  const WalletCard( {
    super.key,
    required this.account,
    required this.at,
    required this.onRefresh,
    required this.onDeposit,
    required this.onWithdraw,
    required this.onTransfer,
  } );

  @override
  Widget build( BuildContext context ) {
    return PinkCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 1. 통장 이름과 번호
          Row(
            crossAxisAlignment: CrossAxisAlignment.baseline,
            textBaseline: TextBaseline.alphabetic,
            spacing: 8,
            children: [
              Text( account.name, style: font( 15, weight: 600, color: AppColors.white ) ),
              Text( account.no, style: font( 13, color: AppColors.white, digit: true ) ),
            ],
          ),
          const SizedBox( height: 10 ),
          // 2. 잔액
          Text( account.balanceText, style: font( 30, weight: 700, color: AppColors.white, digit: true ) ),
          const SizedBox( height: 6 ),
          // 3. 기준 시각 ( 누르면 다시 조회 )
          Row(
            children: [
              Expanded(child: Tap(
                label: "잔액 다시 조회",
                onTap: onRefresh,
                child: Row(
                  spacing: 8,
                  children: [
                    Expanded(child: Text( account.readOnly ? account.copyNotice : at == null ? "잔액 기준 시각 없음" : "${timeText( at! )} 기준 잔액", style: font( 13, color: AppColors.white ) )),
                    const AppIcon( "refresh", size: 16, stroke: 2, color: AppColors.white ),
                  ],
                ),
              )),
            ],
          ),
          const SizedBox( height: 16 ),
          // 4. 버튼 세 개
          Row(
            spacing: 8,
            children: [
              Expanded( child: cardButton( "입금", false, onDeposit ) ),
              Expanded( child: cardButton( "출금", false, onWithdraw ) ),
              Expanded( child: cardButton( "이체", true, onTransfer ) ),
            ],
          ),
        ],
      ),
    );
  }

  // 카드 안 버튼 ( main 이면 흰 바탕 )
  Widget cardButton( String text, bool main, VoidCallback onTap ) {
    return Tap(
      onTap: onTap,
      child: Container(
        height: 48,
        alignment: Alignment.center,
        color: main ? AppColors.white : const Color( 0x1FFFFFFF ),
        child: Text( text, style: font( 15, weight: main ? 700 : 600, color: main ? AppColors.pink : AppColors.white ) ),
      ),
    );
  }
}

// 분홍 카드 바탕 ( 통장 카드와 상품 안내에서 함께 쓴다 )
class PinkCard extends StatelessWidget {
  final double? height;
  final Widget child;

  const PinkCard( { super.key, this.height, required this.child } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      height: height,
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment( -0.5, -1.5 ),
          end: Alignment( 0.5, 1.5 ),
          colors: [ AppColors.pink, AppColors.pinkDark, AppColors.maroon ],
          stops: [ 0, 0.45, 1 ],
        ),
      ),
      child: Stack(
        children: [
          const Positioned.fill( child: Wave( color: Color( 0x21FFFFFF ) ) ),
          Positioned(
            right: 10,
            top: -16,
            child: ExcludeSemantics( child: Text( "₩", style: font( 150, weight: 700, color: const Color( 0x14FFFFFF ), line: 1 ) ) ),
          ),
          Padding( padding: const EdgeInsets.all( 20 ), child: child ),
        ],
      ),
    );
  }
}

// 거래 한 줄 ( 홈 , 계좌 상세 )
class DealRow extends StatelessWidget {
  final Deal deal;
  final VoidCallback onTap;

  const DealRow( { super.key, required this.deal, required this.onTap } );

  @override
  Widget build( BuildContext context ) {
    return Tap(
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric( vertical: 10 ),
        decoration: const BoxDecoration( border: Border( top: BorderSide( color: AppColors.line3 ) ) ),
        child: Row(
          children: [
            // 1. 이름과 시각
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: 2,
                children: [
                  Text( deal.name, style: font( 15, weight: 500 ), maxLines: 1, overflow: TextOverflow.ellipsis ),
                  Text( "${shortText( deal.at )} · ${deal.type}", style: font( 12, color: AppColors.sub, digit: true ), maxLines: 1, overflow: TextOverflow.ellipsis ),
                ],
              ),
            ),
            // 2. 금액과 잔액
            Column(
              crossAxisAlignment: CrossAxisAlignment.end,
              spacing: 2,
              children: [
                Text( signed( deal.amount ), style: font( 15, weight: 600, color: deal.amount > 0 ? AppColors.pink : AppColors.ink, digit: true ) ),
                Text( deal.shortAfter, style: font( 12, color: AppColors.sub, digit: true ) ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

// 카메라 자리 ( preview 에 카메라 화면을 넣으면 그 위에 모서리 표시를 그린다 , 없으면 어두운 네모 )
class CameraBox extends StatelessWidget {
  final double height;
  final String text;
  final double padX;       // 모서리 표시의 양옆 여백
  final double padY;       // 모서리 표시의 위아래 여백
  final Widget? preview;   // 카메라 화면 ( common/camera.dart 의 CameraView )

  const CameraBox( { super.key, required this.height, required this.text, required this.padX, required this.padY, this.preview } );

  @override
  Widget build( BuildContext context ) {
    const BorderSide white = BorderSide( color: AppColors.white, width: 3 );
    return Container(
      height: height,
      color: AppColors.dark,
      child: Stack(
        children: [
          if( preview != null ) Positioned.fill( child: preview! ),
          // 네 모서리
          Positioned( left: padX, top: padY, child: corner( const Border( left: white, top: white ) ) ),
          Positioned( right: padX, top: padY, child: corner( const Border( right: white, top: white ) ) ),
          Positioned( left: padX, bottom: padY, child: corner( const Border( left: white, bottom: white ) ) ),
          Positioned( right: padX, bottom: padY, child: corner( const Border( right: white, bottom: white ) ) ),
          Center( child: Text( text, style: font( 14, color: AppColors.line2 ) ) ),
        ],
      ),
    );
  }

  // 모서리 하나
  Widget corner( Border border ) {
    return Container( width: 26, height: 26, decoration: BoxDecoration( border: border ) );
  }
}

// 얼굴 카메라 자리 ( preview 에 카메라 화면을 넣으면 그 위에 얼굴 네모를 그린다 )
class FaceBox extends StatelessWidget {
  final String text;
  final Widget? preview;   // 카메라 화면 ( common/camera.dart 의 CameraView )

  const FaceBox( { super.key, required this.text, this.preview } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      height: 440,
      color: AppColors.dark,
      child: Stack(
        fit: StackFit.expand,
        children: [
          if( preview != null ) preview!,
          Column(
            mainAxisAlignment: MainAxisAlignment.center,
            spacing: 20,
            children: [
              Container(
                width: 220,
                height: 280,
                decoration: BoxDecoration( border: Border.all( color: AppColors.white, width: 3 ) ),
              ),
              Text( text, style: font( 14, color: AppColors.line2 ) ),
            ],
          ),
        ],
      ),
    );
  }
}

// 주의 글 상자
class WarnBox extends StatelessWidget {
  final String text;

  const WarnBox( this.text, { super.key } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      color: AppColors.warnLight,
      padding: const EdgeInsets.all( 14 ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 10,
        children: [
          const AppIcon( "warn", size: 20, color: AppColors.warn ),
          Expanded( child: AppText( text, style: font( 14, color: AppColors.warn, line: 1.5 ) ) ),
        ],
      ),
    );
  }
}

// 첨부한 파일 한 줄
class FileRow extends StatelessWidget {
  final AttachFile file;
  final VoidCallback onDelete;

  const FileRow( { super.key, required this.file, required this.onDelete } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      constraints: const BoxConstraints( minHeight: 48 ),
      padding: const EdgeInsets.symmetric( horizontal: 12 ),
      decoration: BoxDecoration( color: AppColors.white, border: Border.all( color: AppColors.line2 ) ),
      child: Row(
        spacing: 10,
        children: [
          const AppIcon( "file", size: 18, color: AppColors.pink ),
          Expanded(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text( file.name, style: font( 14 ), maxLines: 1, overflow: TextOverflow.ellipsis ),
                Text( file.size, style: font( 12, color: AppColors.sub ) ),
              ],
            ),
          ),
          TextTap( "삭제", onTap: onDelete, size: 13 ),
        ],
      ),
    );
  }
}

// 점선 버튼 ( 파일 첨부 , 촬영 )
class DashButton extends StatelessWidget {
  final String text;
  final VoidCallback? onTap;

  const DashButton( this.text, { super.key, required this.onTap } );

  @override
  Widget build( BuildContext context ) {
    return Tap(
      onTap: onTap,
      child: CustomPaint(
        foregroundPainter: DashPainter(),
        child: Container(
          height: 48,
          color: AppColors.white,
          alignment: Alignment.center,
          child: Text( text, style: font( 14, weight: 500, color: onTap == null ? AppColors.mute : AppColors.text ) ),
        ),
      ),
    );
  }
}

// 점선 네모를 그리는 클래스
class DashPainter extends CustomPainter {

  @override
  void paint( Canvas canvas, Size size ) {
    final Paint pen = Paint();
    pen.color = AppColors.mute;
    pen.strokeWidth = 1.5;
    // 위아래 줄 : 4칸 긋고 4칸 띄기
    for( double x = 0; x < size.width; x += 8 ){
      canvas.drawLine( Offset( x, 0.75 ), Offset( x + 4, 0.75 ), pen );
      canvas.drawLine( Offset( x, size.height - 0.75 ), Offset( x + 4, size.height - 0.75 ), pen );
    }
    // 양옆 줄
    for( double y = 0; y < size.height; y += 8 ){
      canvas.drawLine( Offset( 0.75, y ), Offset( 0.75, y + 4 ), pen );
      canvas.drawLine( Offset( size.width - 0.75, y ), Offset( size.width - 0.75, y + 4 ), pen );
    }
  }

  @override
  bool shouldRepaint( DashPainter old ) {
    return false;
  }
}

// 파일 첨부와 촬영 버튼 , 첨부한 파일 목록
class AttachBox extends StatelessWidget {
  static const int max = 5;                // 최대 5개

  final String title;
  final List<AttachFile> files;
  final VoidCallback onAttach;
  final VoidCallback? onCamera;
  final void Function( AttachFile file ) onDelete;

  const AttachBox( {
    super.key,
    required this.title,
    required this.files,
    required this.onAttach,
    required this.onCamera,
    required this.onDelete,
  } );

  @override
  Widget build( BuildContext context ) {
    final bool full = files.length >= max;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 8,
      children: [
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text( title, style: font( 14, weight: 600 ) ),
            Text( "사진·PDF, 최대 $max개", style: font( 12, color: AppColors.sub ) ),
          ],
        ),
        for( final AttachFile file in files ) FileRow( file: file, onDelete: () { onDelete( file ); } ),
        if (onCamera == null)
          DashButton("파일 첨부", onTap: full ? null : onAttach)
        else
          TwoButtons(
            left: DashButton("파일 첨부", onTap: full ? null : onAttach),
            right: DashButton("촬영", onTap: full ? null : onCamera),
          ),
      ],
    );
  }
}

// 진행 상태 목록
class StepList extends StatelessWidget {
  final List<ExplainStep> steps;

  const StepList( this.steps, { super.key } );

  @override
  Widget build( BuildContext context ) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for( int i = 0; i < steps.length; i++ ) stepLine( steps[i], i == steps.length - 1 ),
      ],
    );
  }

  // 한 단계 ( last : 마지막이면 아래 선이 없다 )
  Widget stepLine( ExplainStep step, bool last ) {
    return ConstrainedBox(
      constraints: BoxConstraints( minHeight: last ? 38 : 52 ),
      child: IntrinsicHeight(
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 12,
          children: [
            // 1. 네모와 선
            SizedBox(
              width: 16,
              child: Column(
                children: [
                  stepMark( step.kind ),
                  if( !last ) Expanded( child: Container( width: 2, margin: const EdgeInsets.symmetric( vertical: 2 ), color: AppColors.line2 ) ),
                ],
              ),
            ),
            // 2. 글
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: 1,
                children: [
                  Text( step.title, style: font( 15, weight: 600 ) ),
                  Text( step.text, style: font( 13, color: AppColors.sub, digit: true ) ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  // 단계 네모 ( done 끝남 , now 진행 중 , wait 대기 , no 거부 )
  Widget stepMark( String kind ) {
    Color back = AppColors.white;
    Color edge = AppColors.line;
    double width = 2;
    if( kind == "done" ){ back = AppColors.pink; edge = AppColors.pink; }
    if( kind == "no" ){ back = AppColors.red; edge = AppColors.red; }
    if( kind == "now" ){ edge = AppColors.pink; width = 4; }
    return Container(
      width: 16,
      height: 16,
      decoration: BoxDecoration( color: back, border: Border.all( color: edge, width: width ) ),
    );
  }
}
