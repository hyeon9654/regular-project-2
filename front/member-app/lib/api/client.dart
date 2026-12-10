import "dart:async";
import "dart:convert";
import "package:flutter/foundation.dart";
import "package:http/http.dart" as http;
import "../data/session.dart";

// 예시 값으로 화면만 보는 상태
//   true  : 서버에 요청하지 않고 data/sample.dart 의 예시 값을 쓴다
//   false : 서버1 API 를 부른다 (--dart-define=IS_EXAMPLE=false)
const bool isExample = bool.fromEnvironment("IS_EXAMPLE", defaultValue: true);

// 서버1 주소
//   휴대폰 : 10.0.2.2 는 안드로이드 에뮬레이터에서 내 PC 를 부르는 주소
//   크롬 ( 웹 ) : 빈칸이면 앱과 같은 주소 ( localhost:4000 ) 로 보내고 , web_dev_config.yaml 의 proxy 가 서버1 ( 8080 ) 로 넘긴다
const String baseUrl = kIsWeb ? "" : "http://10.0.2.2:8080";

// 서버1 이 돌려준 오류 { code , message }
class ApiError implements Exception {
  final String code;
  final String message;

  ApiError( this.code, this.message );
}

// 서버1 에 요청을 보내는 클래스
class Client {

  // 1. 조회
  Future<dynamic> get( String path ) async {
    checkPath( path );
    return await answer( http.get( Uri.parse( baseUrl + path ), headers: headers() ) );
  }

  // 2. 등록
  Future<dynamic> post( String path, Map<String, dynamic> body ) async {
    checkPath( path );
    return await answer( http.post( Uri.parse( baseUrl + path ), headers: headers(), body: jsonEncode( body ) ) );
  }

  Future<void> patch(String path) async {
    checkPath(path);
    await answer(http.patch(Uri.parse(baseUrl + path), headers: headers()));
  }

  // 3. 아직 정해지지 않은 경로면 보내지 않는다
  void checkPath( String path ) {
    if( path.startsWith( "[" ) ){ throw ApiError( "NO_PATH", "서버 경로가 아직 정해지지 않았어요." ); }
  }

  // 4. 머리글 : 로그인했으면 토큰을 붙인다 ( 토큰이 있는 요청은 서버1 이 CSRF 를 확인하지 않는다 )
  Map<String, String> headers() {
    final Map<String, String> result = { "Content-Type": "application/json" };
    if( Session.accessToken.isNotEmpty ){ result["Authorization"] = "Bearer ${Session.accessToken}"; }
    return result;
  }

  // 5. 답 받기
  Future<dynamic> answer( Future<http.Response> request ) async {
    // 5-1. 10초 안에 답이 없으면 처리됐는지 알 수 없다
    final http.Response response;
    try {
      response = await request.timeout( const Duration( seconds: 10 ) );
    } catch( e ) {
      throw ApiError( "NO_ANSWER", "서버에 연결하지 못했어요. 잠시 뒤 다시 시도해 주세요." );
    }
    // 5-2. 글자를 값으로 바꾼다 ( utf8 로 읽어야 한글이 깨지지 않는다 )
    dynamic data;
    try {
      final String text = utf8.decode( response.bodyBytes );
      data = text.isEmpty ? null : jsonDecode( text );
    } catch( e ) {
      data = null;
    }
    // 5-3. 200번대면 값을 돌려주고 , 아니면 서버가 보낸 오류 글을 넘긴다
    if( response.statusCode >= 200 && response.statusCode < 300 ){ return data; }
    if( data is Map && data["message"] != null ){
      throw ApiError( data["code"].toString(), data["message"].toString() );
    }
    throw ApiError( "ERROR", "요청을 처리하지 못했어요." );
  }

  // 6. 사진 보내기 ( M13 신분증 , M15 얼굴 ) , files 에는 { 보낼 이름 : 휴대폰 안의 파일 위치 } 를 넣는다
  Future<dynamic> upload( String path, Map<String, String> files ) async {
    checkPath( path );
    final http.MultipartRequest request = http.MultipartRequest( "POST", Uri.parse( baseUrl + path ) );
    // 토큰만 붙인다 ( Content-Type 은 http 패키지가 사진을 나누는 표시와 함께 정한다 )
    if( Session.accessToken.isNotEmpty ){ request.headers["Authorization"] = "Bearer ${Session.accessToken}"; }
    for( final String name in files.keys ){
      request.files.add( await http.MultipartFile.fromPath( name, files[name]! ) );
    }
    return await answer( request.send().then( http.Response.fromStream ) );
  }
}

final Client client = Client();
