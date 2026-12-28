import "dart:math";
import "dart:convert";
import "package:flutter/foundation.dart";
import "package:shared_preferences/shared_preferences.dart";
import "../api/client.dart";
import "sample.dart";

// 로그인한 동안 앱이 기억하는 값 ( 기기 번호와 가입 표시만 휴대폰에 저장하고 , 나머지는 앱을 끄면 사라진다 )
class Session {
  static String deviceUuid = "";        // 이 브라우저나 앱 저장소의 기기 번호는 loadDevice에서 불러온다
  static bool joined = false;            // 이 휴대폰으로 가입했는지 ( false 면 앱을 켤 때 회원가입부터 )
  static String _accessToken = "";
  static final ValueNotifier<int> authenticationChanges = ValueNotifier(0);
  static int get authEpoch => authenticationChanges.value;
  static String get accessToken => _accessToken;
  static set accessToken(String value) {
    _accessToken = value;
    authenticationChanges.value++;
  }

  // 서버가 발급한 JWT의 sub/role은 앱 내 분리에만 사용한다.
  // 서명·권한·계좌 소유권의 실제 검증은 서버가 수행한다. 이름/기기 번호를 회원 키로 쓰지 않는다.
  static String? get customerId {
    try {
      final parts = accessToken.split('.');
      if (parts.length != 3) return null;
      final value = jsonDecode(utf8.decode(base64Url.decode(base64Url.normalize(parts[1]))));
      if (value is! Map || value['role'] != 'CUSTOMER') return null;
      final sub = value['sub'];
      final exp = value['exp'];
      if (sub is! String || !RegExp(r'^[1-9][0-9]*$').hasMatch(sub) ||
          BigInt.parse(sub) > BigInt.parse('9223372036854775807') ||
          exp is! num || !exp.isFinite || exp <= DateTime.now().millisecondsSinceEpoch ~/ 1000) return null;
      return sub;
    } catch (_) {
      return null;
    }
  }
  static String memberName = "";         // 회원 이름
  static bool frozen = false;            // 내 계좌가 동결됐는지
  static bool submitted = false;         // 소명서류를 냈는지

  static const String deviceKey = "deviceUuid";     // 휴대폰 저장소에서 기기 번호를 찾는 이름
  static const String joinedKey = "joined";         // 휴대폰 저장소에서 가입 표시를 찾는 이름
  // 확인용 마스터 앱을 빌드할 때만 넣는 기기 번호 ( --dart-define=DEVICE_UUID=... , 보통 앱은 빈칸 ) : 값은 저장소에 적지 않는다
  static const String masterDevice = String.fromEnvironment( "DEVICE_UUID" );
  // 체험 앱을 빌드할 때만 넣는 간편비밀번호 ( --dart-define=DEMO_PIN=... ) : 있으면 로그인 화면에 체험 버튼이 보인다 , 값은 저장소에 적지 않는다
  static const String demoPin = String.fromEnvironment( "DEMO_PIN" );
  static bool get isDemo => masterDevice.isNotEmpty && demoPin.isNotEmpty;

  // 기기 번호와 가입 표시 불러오기 : 앱을 켤 때 한 번 부른다. 처음 켰으면 기기 번호를 새로 만들어 저장한다 ( 앱을 지우면 같이 지워진다 )
  static Future<void> loadDevice() async {
    // 마스터 앱이면 이미 등록된 기기 번호를 쓰고 바로 간편비밀번호 로그인부터 ( 휴대폰에 저장된 기기 번호는 건드리지 않는다 )
    if( masterDevice.isNotEmpty ){
      deviceUuid = masterDevice;
      joined = true;
      return;
    }
    final SharedPreferences store = await SharedPreferences.getInstance();      // 📦 shared_preferences 제공 : 휴대폰에 작은 값 저장
    String? saved = store.getString( deviceKey );
    if( saved == null || saved.isEmpty ){
      saved = makeUuid();
      await store.setString( deviceKey, saved );
    }
    deviceUuid = saved;
    joined = store.getBool( joinedKey ) ?? false;
  }

  // 가입 표시 바꾸기 : 가입하면 true , 서버가 모르는 기기라고 하면 false
  static Future<void> setJoined( bool value ) async {
    joined = value;
    final SharedPreferences store = await SharedPreferences.getInstance();
    await store.setBool( joinedKey, value );
  }

  // 무작위 UUID 만들기 ( 버전 4 모양 : 8-4-4-4-12 , 16진수 )
  static String makeUuid() {
    final Random random = Random.secure();                                       // 맞히기 어려운 무작위 숫자
    final List<int> bytes = List<int>.generate( 16, ( index ) { return random.nextInt( 256 ); } );
    bytes[6] = ( bytes[6] & 0x0f ) | 0x40;                                       // 버전 4 표시
    bytes[8] = ( bytes[8] & 0x3f ) | 0x80;                                       // 규격 표시
    final String hex = bytes.map( ( byte ) { return byte.toRadixString( 16 ).padLeft( 2, "0" ); } ).join();
    return "${hex.substring( 0, 8 )}-${hex.substring( 8, 12 )}-${hex.substring( 12, 16 )}-${hex.substring( 16, 20 )}-${hex.substring( 20 )}";
  }

  // 지금 시각 ( 예시 상태에서는 원본 화면의 날짜를 쓴다 )
  static DateTime now() {
    return isExample ? Sample.now : DateTime.now();
  }

  // 로그아웃 : 로그인한 동안 기억한 값을 지운다 ( 기기 번호는 남겨서 다음에도 간편비밀번호로 로그인한다 )
  // 미확정 원본은 별도의 회원별 메모리에만 남는다. 같은 회원 재인증 시 조회하며 앱 종료 시 소멸한다.
  static void clear() {
    accessToken = "";
    memberName = "";
    frozen = false;
    submitted = false;
  }
}
