import "dart:convert";
import "package:webview_flutter/webview_flutter.dart";
import "frame.dart";
import "font.dart";
import "ui.dart";

// 주소 검색 화면 ( M5 회원가입 )
//   앱 안 웹뷰에 카카오 ( 다음 ) 우편번호 검색을 띄운다. 키 , 가입 없이 쓰는 무료 서비스
//   사용자가 주소를 고르면 도로명주소 ( 건물 이름 ) 를 돌려주고 화면을 닫는다. 그냥 뒤로 가면 null
//   서버1 , 서버2 는 바뀌지 않는다. 고른 주소 + 상세 주소를 지금처럼 글자로 보낸다
class AddressSearchScreen extends StatefulWidget {
  const AddressSearchScreen( { super.key } );

  // 검색 화면을 열고 고른 주소를 받는다
  static Future<String?> open( BuildContext context ) {
    return Navigator.push<String>( context, MaterialPageRoute<String>( builder: ( context ) { return const AddressSearchScreen(); } ) );
  }

  @override
  State<AddressSearchScreen> createState() { return _AddressSearchScreenState(); }
}

class _AddressSearchScreenState extends State<AddressSearchScreen> {

  // 웹뷰에 넣을 페이지 : 카카오 우편번호 검색을 화면 가득 펼치고 , 고르면 App 통로로 앱에 알린다
  static const String page = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>html, body, #box { margin: 0; width: 100%; height: 100%; }</style>
</head>
<body>
<div id="box"></div>
<script src="https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js" onerror="App.postMessage('fail')"></script>
<script>
  new daum.Postcode( {
    width: "100%",
    height: "100%",
    oncomplete: function( data ) {
      try {
        var road = data.roadAddress || data.jibunAddress;
        var building = data.buildingName ? " (" + data.buildingName + ")" : "";
        App.postMessage( JSON.stringify( { road: road + building } ) );
      } catch( e ) {
        App.postMessage( "error:" + e );
      }
    }
  } ).embed( document.getElementById( "box" ) );
</script>
</body>
</html>
""";

  late final WebViewController web;
  String error = "";       // 검색 페이지를 불러오지 못했을 때

  @override
  void initState() {
    super.initState();
    web = WebViewController()
      ..setJavaScriptMode( JavaScriptMode.unrestricted )                    // 카카오 검색 페이지는 자바스크립트로 돈다
      ..addJavaScriptChannel( "App", onMessageReceived: onMessage )         // 페이지가 App.postMessage 로 앱에 알린다
      // baseUrl 을 주는 까닭 : 없으면 페이지 주소가 about:blank 가 되어 , 검색 결과 iframe 이 고른 주소를 이 페이지로 돌려보내지 못한다 ( 눌러도 반응 없음 )
      ..loadHtmlString( page, baseUrl: "https://localhost" );
  }

  // 페이지가 보낸 글 : 'fail' 이면 불러오기 실패 , 'error:' 로 시작하면 고른 주소를 읽지 못함 , 아니면 { road } 모양의 고른 주소
  void onMessage( JavaScriptMessage message ) {
    if( !mounted ){ return; }
    if( message.message == "fail" ){
      setState( () { error = "주소 검색을 불러오지 못했어요. 인터넷 연결을 확인해 주세요"; } );
      return;
    }
    if( message.message.startsWith( "error:" ) ){
      setState( () { error = "주소를 받지 못했어요. 다시 시도해 주세요 ( ${ message.message.substring( 6 ) } )"; } );
      return;
    }
    final Map<String, dynamic> data = jsonDecode( message.message ) as Map<String, dynamic>;
    Navigator.pop( context, ( data[ "road" ] as String ).trim() );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "주소 검색" ),
      body: error.isNotEmpty
          ? Padding( padding: const EdgeInsets.all( 20 ), child: errorText( error ) )
          : WebViewWidget( controller: web ),
    );
  }
}
