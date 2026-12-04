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
import "open_id_check.dart";

// M13 계좌 개설 4/8 신분증 촬영
class OpenIdPhotoScreen extends StatefulWidget {
  final OpenForm form;

  const OpenIdPhotoScreen( { super.key, required this.form } );

  @override
  State<OpenIdPhotoScreen> createState() { return _OpenIdPhotoScreenState(); }
}

class _OpenIdPhotoScreenState extends State<OpenIdPhotoScreen> {

  final AppCamera camera = AppCamera();      // 뒤 카메라
  bool busy = false;       // 찍고 보내는 동안 true ( 두 번 누르지 않게 )
  bool away = false;       // 다음 화면에 가 있는 동안 true ( 카메라를 꺼 둔다 )
  String error = "";       // 서버1 이 보낸 오류

  // 촬영 : 사진을 서버1 에 보내면 서버3 이 주민등록증인지 운전면허증인지 보고 글자를 읽어 돌려준다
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
    // 2. 보내고 읽은 값 받기
    try {
      widget.form.card = await accountApi.readIdCard( photo );
    } on ApiError catch( e ) {
      error = e.message;
    }
    // 3. 사진은 휴대폰에 남기지 않는다 ( 주민등록번호가 다 보이는 사진이다 )
    camera.forget( photo );
    if( !mounted ){ return; }
    if( error.isNotEmpty ){
      setState( () { busy = false; } );
      return;
    }
    // 4. 확인 화면에 가 있는 동안 카메라를 끄고 , 다시 찍으러 돌아오면 켠다
    setState( () {
      busy = false;
      away = true;
    } );
    await Go.to( context, OpenIdCheckScreen( form: widget.form ) );
    if( !mounted ){ return; }
    setState( () { away = false; } );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "4 / 8" ),
      body: AppBody(
        children: [
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 8,
            children: [
              question( "신분증을 촬영해 주세요" ),
              subText( "주민등록증 또는 운전면허증" ),
            ],
          ),
          CameraBox(
            height: 380,
            text: "테두리 안에 맞춰 주세요",
            padX: 24,
            padY: 94,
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
