import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/camera.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "open_password.dart";

// M15 계좌 개설 6/8 얼굴 촬영
class OpenFaceScreen extends StatefulWidget {
  final OpenForm form;

  const OpenFaceScreen( { super.key, required this.form } );

  @override
  State<OpenFaceScreen> createState() { return _OpenFaceScreenState(); }
}

class _OpenFaceScreenState extends State<OpenFaceScreen> {

  final AppCamera camera = AppCamera( front: true );     // 앞 카메라
  bool busy = false;       // 찍고 보내는 동안 true ( 두 번 누르지 않게 )
  bool away = false;       // 다음 화면에 가 있는 동안 true ( 카메라를 꺼 둔다 )
  String error = "";       // 서버1 이 보낸 오류

  // 촬영 : 얼굴 사진을 서버1 에 보내 보관한다
  Future<void> onShot() async {
    // 1. 찍기
    setState( () {
      busy = true;
      error = "";
    } );
    final String photo = await camera.shot();
    if( photo.isEmpty ){
      setState( () { busy = false; } );
      return;
    }
    // 2. 보내기
    try {
      await accountApi.sendFace( photo );
    } on ApiError catch( e ) {
      error = e.message;
    }
    // 3. 사진은 휴대폰에 남기지 않는다
    camera.forget( photo );
    if( !mounted ){ return; }
    if( error.isNotEmpty ){
      setState( () { busy = false; } );
      return;
    }
    // 4. 비밀번호 화면에 가 있는 동안 카메라를 끄고 , 돌아오면 켠다
    setState( () {
      busy = false;
      away = true;
    } );
    await Go.to( context, OpenPasswordScreen( form: widget.form ) );
    if( !mounted ){ return; }
    setState( () { away = false; } );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "6 / 8" ),
      body: AppBody(
        children: [
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 8,
            children: [
              question( "얼굴을 촬영해 주세요" ),
              subText( "찍은 사진은 본인 확인 기록으로 보관해요" ),
            ],
          ),
          FaceBox(
            text: "네모 안에 얼굴을 맞춰 주세요",
            preview: away ? null : CameraView( camera: camera, onChanged: () { setState( () { } ); } ),
          ),
          if( camera.error.isNotEmpty ) errorText( camera.error ),
          if( error.isNotEmpty ) errorText( error ),
        ],
      ),
      // 카메라가 켜진 뒤에 누를 수 있다
      footer: AppFooter( children: [ AppButton( "촬영", onTap: camera.ready && !busy ? onShot : null ) ] ),
    );
  }
}
