import "dart:io";
import "package:camera/camera.dart";
import "package:flutter/foundation.dart";
import "../api/client.dart";
import "ui.dart";

// 카메라 ( M13 신분증 촬영 , M15 얼굴 촬영 )
//   화면의 state 가 AppCamera 하나를 만들어 CameraView 에 넘기고 , 촬영 버튼을 누르면 shot 을 부른다
//   앱이 뒤로 갔다 오면 끄고 켜는 일은 안드로이드 CameraX 가 맡는다
//   크롬 ( 웹 ) 에서는 PC 카메라를 쓴다. 예시 상태에서는 카메라가 없어도 촬영을 누르면 넘어간다

// 예시 상태에서 카메라 없이 넘어갈 때 사진 자리에 넣는 값 ( 예시 값은 사진을 보지 않는다 )
const String examplePhoto = "example";

// 1. 카메라 하나
class AppCamera {
  final bool front;                  // true 이면 앞 카메라 ( 얼굴 ) , false 이면 뒤 카메라 ( 신분증 )
  CameraController? controller;      // 켜져 있을 때만 있다
  bool starting = false;             // 켜는 중이면 true ( 처음에는 권한 창이 떠 있다 )
  bool cancel = false;               // 켜는 중에 화면을 떠나면 true ( 다 켜진 뒤 바로 끈다 )
  String error = "";                 // 켜거나 찍지 못한 이유

  AppCamera( { this.front = false } );

  // 1-1. 찍을 수 있는지
  //      예시 상태에서는 카메라를 켜지 못했어도 찍을 수 있다 ( 크롬으로 보는 PC 에 카메라가 없거나 권한을 막았을 때 )
  bool get ready {
    if( controller != null ){ return true; }
    return joinExample && !starting && error.isNotEmpty;
  }

  // 1-2. 켜기 ( 처음 켤 때 휴대폰이 카메라 권한을 묻는다 )
  Future<void> start() async {
    if( starting || controller != null ){ return; }      // 이미 켜는 중이거나 켜져 있다
    starting = true;
    cancel = false;
    try {
      // 휴대폰의 카메라 가운데 앞 또는 뒤를 고른다
      final List<CameraDescription> cameras = await availableCameras();
      final CameraLensDirection want = front ? CameraLensDirection.front : CameraLensDirection.back;
      final CameraDescription camera = cameras.firstWhere( ( item ) { return item.lensDirection == want; }, orElse: () { return cameras.first; } );
      // 글자가 잘 보이게 높은 화질로 , 소리는 쓰지 않는다
      final CameraController next = CameraController( camera, ResolutionPreset.veryHigh, enableAudio: false );
      await next.initialize();
      if( cancel ){
        await next.dispose();
      } else {
        controller = next;
        error = "";
      }
    } on CameraException catch( e ) {
      error = e.code == "CameraAccessDenied" ? "카메라 권한을 허용해 주세요. 휴대폰 설정의 애플리케이션에서 바꿀 수 있어요." : "카메라를 켜지 못했어요";
    } catch( e ) {
      error = "카메라를 켜지 못했어요";       // 카메라가 없는 기기 , 화면 확인용 시험
    }
    // 예시 상태에서는 켜지 못해도 넘어갈 수 있다고 알린다
    if( joinExample && controller == null && error.isNotEmpty ){ error = "카메라를 켜지 못했어요. 예시 상태라 촬영을 누르면 넘어가요"; }
    starting = false;
  }

  // 1-3. 찍기 : 사진 파일 위치를 돌려준다 ( 찍지 못하면 빈칸 , 예시 상태에서 카메라가 없으면 examplePhoto )
  Future<String> shot() async {
    final CameraController? now = controller;
    if( now == null && ready ){ return examplePhoto; }
    if( now == null || now.value.isTakingPicture ){ return ""; }
    try {
      final XFile file = await now.takePicture();
      error = "";
      return file.path;
    } on CameraException {
      error = "사진을 찍지 못했어요. 다시 눌러 주세요";
      return "";
    }
  }

  // 1-4. 찍은 사진 지우기 ( 서버1 에 보낸 뒤 휴대폰에는 남기지 않는다 )
  //      크롬 ( 웹 ) 에서는 사진이 파일이 아니라 브라우저 메모리에 있어서 지울 파일이 없다
  void forget( String photo ) {
    if( kIsWeb || photo == examplePhoto ){ return; }
    final File file = File( photo );
    if( file.existsSync() ){ file.deleteSync(); }
  }

  // 1-5. 끄기
  Future<void> stop() async {
    if( starting ){ cancel = true; }        // 켜는 중이면 다 켜진 뒤에 끈다
    final CameraController? old = controller;
    controller = null;
    if( old != null ){ await old.dispose(); }
  }
}

// 2. 카메라 화면 ( 화면에 나오면 켜고 빠지면 끈다. 상자를 꽉 채우고 넘치는 부분은 자른다 )
class CameraView extends StatefulWidget {
  final AppCamera camera;
  final VoidCallback onChanged;      // 켜졌거나 켜지 못했을 때 부르는 일 ( 버튼과 오류 글을 다시 그린다 )

  const CameraView( { super.key, required this.camera, required this.onChanged } );

  @override
  State<CameraView> createState() { return _CameraViewState(); }
}

class _CameraViewState extends State<CameraView> {

  @override
  void initState() {
    super.initState();
    turnOn();
  }

  @override
  void dispose() {
    widget.camera.stop();
    super.dispose();
  }

  // 켜고 , 끝나면 알린다
  Future<void> turnOn() async {
    await widget.camera.start();
    if( mounted ){ widget.onChanged(); }
  }

  @override
  Widget build( BuildContext context ) {
    final CameraController? controller = widget.camera.controller;
    if( controller == null ){ return const SizedBox(); }       // 켜는 중이거나 켜지 못했다
    // 카메라는 가로가 긴 크기로 알려 주므로 세로 화면에서는 가로와 세로를 바꾼다
    final Size size = controller.value.previewSize!;
    return ClipRect(
      child: FittedBox(
        fit: BoxFit.cover,
        child: SizedBox( width: size.height, height: size.width, child: CameraPreview( controller ) ),
      ),
    );
  }
}
