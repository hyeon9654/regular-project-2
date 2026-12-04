import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";

// 촬영 화면을 열고 찍은 파일을 받아 온다 ( 그냥 돌아오면 null )
Future<AttachFile?> openCamera( BuildContext context, int number ) async {
  return await Navigator.push<AttachFile>(
    context,
    MaterialPageRoute<AttachFile>( builder: ( context ) { return ExplainCameraScreen( number: number ); } ),
  );
}

// M44 소명서류 촬영
class ExplainCameraScreen extends StatelessWidget {
  final int number;       // 몇 번째 파일인지

  const ExplainCameraScreen( { super.key, required this.number } );

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "소명서류 촬영" ),
      body: AppBody(
        children: [
          question( "서류를 촬영해 주세요" ),
          const CameraBox( height: 500, text: "서류를 네모 안에 맞춰 주세요", padX: 24, padY: 24 ),
        ],
      ),
      footer: AppFooter(
        children: [
          // 카메라 패키지를 붙이면 여기서 사진을 찍고 그 파일을 돌려준다
          AppButton( "촬영", onTap: () { Navigator.pop( context, AttachFile( "촬영한_서류_$number.jpg", "1.0MB" ) ); } ),
        ],
      ),
    );
  }
}
