import "dart:async";
import "dart:convert";
import "package:camera/camera.dart";
import "package:flutter/foundation.dart";
import "package:http/http.dart" as http;
import "package:http_parser/http_parser.dart";
import "../data/session.dart";

// 실서비스 기본값은 기존 API 조회다. 예시 데이터는 명시적 개발·테스트 빌드에서만 선택한다.
//   isExample   : 홈 , 거래 내역 , 입출금 , 이체 , 동결 , 소명
//   joinExample : 회원가입 , 로그인 , 계좌 개설의 테스트 전용 전환 (기본 false)
//   true  : 서버에 요청하지 않고 data/sample.dart 의 예시 값을 쓴다
//   false : 서버1 API 를 부른다 (--dart-define=IS_EXAMPLE=false)
//   joinExample 는 화면 시험 ( flutter test ) 이 서버 없이 돌도록 true 로 바꿀 수 있게 const 가 아니다
// Release builds never display fixtures. Debug/profile fixtures require explicit opt-in.
const bool isExample = !kReleaseMode && bool.fromEnvironment("IS_EXAMPLE", defaultValue: false);
// 계좌·원장 조회와 금융 요청 전송은 따로 선택한다.
const bool serverReads = !isExample || bool.fromEnvironment("SERVER_READS", defaultValue: false);
const bool serverTransfers = !isExample && serverReads &&
    bool.fromEnvironment("SERVER_TRANSFERS");
bool joinExample = false;

// 서버1 주소 : flutter run --dart-define=API_URL=http://... 로 바꿀 수 있다
//   에뮬레이터 : 10.0.2.2 는 안드로이드 에뮬레이터에서 내 PC 를 부르는 주소 ( 기본값 )
//   실기기 USB : adb reverse tcp:8080 tcp:8080 을 한 뒤 http://localhost:8080
//   크롬 ( 웹 ) : 빈칸이면 앱과 같은 주소 ( localhost:4000 ) 로 보내고 , web_dev_config.yaml 의 proxy 가 서버1 ( 8080 ) 로 넘긴다
const String baseUrl = String.fromEnvironment( "API_URL", defaultValue: kIsWeb ? "" : "http://10.0.2.2:8080" );

// 서버1 이 돌려준 오류 { code , message }
class ApiError implements Exception {
  final String code;
  final String message;

  final int? statusCode;
  ApiError( this.code, this.message, {this.statusCode} );
}

// 서버1 에 요청을 보내는 클래스
class Client {
  final http.Client transport;
  final String url;

  Client({http.Client? transport, this.url = baseUrl})
      : transport = transport ?? http.Client();

  // 로그인 시간이 지났을 때 할 일 ( main.dart 가 첫 화면으로 보내는 일을 넣는다 )
  VoidCallback? onTimeOver;

  // 1. 조회
  Future<dynamic> get( String path ) async {
    checkPath( path );
    return await answer( path, transport.get( Uri.parse( url + path ), headers: headers() ) );
  }

  // 2. 등록 ( 기록을 고치지 않고 새로 더하는 일이라 모두 POST 를 쓴다 ) , 본문이 없는 요청은 body 를 비운다
  Future<dynamic> post( String path, [ Map<String, dynamic>? body ] ) async {
    return postJson(path, body == null ? null : jsonEncode(body));
  }

  // 정수 금액을 JSON 숫자 토큰 그대로 보내는 거래 원본도 같은 인증·시간 제한을 사용한다.
  Future<dynamic> postJson(String path, String? body) async {
    checkPath( path );
    return await answer(path, transport.post(Uri.parse(url + path), headers: headers(), body: body));
  }

  // 2-1. 바꾸기 ( 내 정보 수정 : 서버1 이 PUT 으로 받는다 , 원장에는 새 판 줄로 더해진다 )
  Future<dynamic> put(String path, Map<String, dynamic> body) {
    checkPath(path);
    return answer(path, transport.put(Uri.parse(url + path), headers: headers(), body: jsonEncode(body)));
  }

  Future<dynamic> postMultipart(String path, Map<String, String> fields, List<http.MultipartFile> files) {
    checkPath(path);
    final request = http.MultipartRequest("POST", Uri.parse(url + path));
    request.headers.addAll(headers()..remove("Content-Type"));
    request.fields.addAll(fields);
    request.files.addAll(files);
    return answer(path, transport.send(request).then(http.Response.fromStream));
  }

  Future<void> patch(String path) async {
    checkPath(path);
    await answer(path, http.patch(Uri.parse(baseUrl + path), headers: headers()));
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
  Future<dynamic> answer( String path, Future<http.Response> request ) async {
    final int authEpoch = Session.authEpoch;
    // 5-1. 답이 없으면 처리됐는지 알 수 없다 ( 사진은 구글 , AWS 를 거쳐서 오래 걸려 30초까지 기다린다 )
    final http.Response response;
    try {
      response = await request.timeout( const Duration( seconds: 30 ) );
    } catch( e ) {
      throw ApiError( "NO_ANSWER", "서버에 연결하지 못했어요. 잠시 뒤 다시 시도해 주세요." );
    }
    // 이전 회원 요청의 성공/401 응답이 새 세션의 화면이나 토큰을 변경하지 않게 한다.
    if (Session.authEpoch != authEpoch) {
      throw ApiError("SESSION_CHANGED", "인증 상태가 변경되어 이전 요청 응답을 사용하지 않습니다");
    }
    // 5-2. 글자를 값으로 바꾼다 ( utf8 로 읽어야 한글이 깨지지 않는다 )
    dynamic data;
    try {
      final String text = utf8.decode( response.bodyBytes );
      data = text.isEmpty ? null : jsonDecode( text );
    } catch( e ) {
      data = null;
    }
    // 5-3. 200번대면 값을 돌려준다
    if( response.statusCode >= 200 && response.statusCode < 300 ){ return data; }
    // 5-4. 로그인한 뒤 부르는 API 가 401 UNAUTHORIZED 면 토큰이 15분 지났거나 잘못됐다 → 기억한 값을 지우고 첫 화면으로
    //      ( 로그인 , 가입 주소의 401 과 PIN_MISMATCH 같은 다른 코드의 401 은 간편비밀번호가 틀렸다는 뜻이라 그대로 글을 보여 준다 )
    final String code = data is Map && data["code"] != null ? data["code"].toString() : "UNAUTHORIZED";
    if( response.statusCode == 401 && code == "UNAUTHORIZED" && !path.startsWith( "/api/auth/" ) ){
      Session.clear();
      onTimeOver?.call();
      throw ApiError( "UNAUTHORIZED", "로그인 시간이 지났어요. 다시 로그인해 주세요.", statusCode: 401 );
    }
    // 5-5. 서버가 보낸 오류 글을 넘긴다
    if( data is Map && data["message"] != null ){
      throw ApiError( data["code"].toString(), data["message"].toString(), statusCode: response.statusCode );
    }
    throw ApiError( "ERROR", "요청을 처리하지 못했어요.", statusCode: response.statusCode );
  }

  // 6. 사진 보내기 ( M13 신분증 , M15 얼굴 )
  //    photo : 카메라가 준 사진 위치 , name : 서버가 받는 칸 이름 , fields : 사진과 같이 보낼 글자 칸
  //    휴대폰과 크롬 모두 되도록 사진을 바이트로 읽어서 보내고 , 서버가 jpg 인지 보도록 종류를 붙인다
  Future<dynamic> upload( String path, String name, String photo, [ Map<String, String> fields = const { } ] ) async {
    checkPath( path );
    final http.MultipartRequest request = http.MultipartRequest( "POST", Uri.parse( baseUrl + path ) );
    // 토큰만 붙인다 ( Content-Type 은 http 패키지가 사진을 나누는 표시와 함께 정한다 )
    if( Session.accessToken.isNotEmpty ){ request.headers["Authorization"] = "Bearer ${Session.accessToken}"; }
    request.fields.addAll( fields );
    final Uint8List bytes = await XFile( photo ).readAsBytes();                     // XFile : 카메라 패키지가 주는 파일 ( 휴대폰 , 웹 모두 읽힌다 )
    request.files.add( http.MultipartFile.fromBytes(
      name,
      bytes,
      filename: "photo.jpg",
      contentType: MediaType( "image", "jpeg" ),                                   // 📦 http_parser 제공 : image/jpeg 표시
    ) );
    return await answer( path, request.send().then( http.Response.fromStream ) );
  }
}

final Client client = Client();
