import "../api/client.dart";
import "sample.dart";

// 로그인한 동안 앱이 기억하는 값 ( 앱을 끄면 사라진다 )
class Session {
  static String deviceUuid = "";         // 등록된 기기 번호 ( 휴대폰에 저장하는 방법은 기기 등록 API 와 함께 정한다 )
  static String accessToken = "";        // 서버1 이 준 토큰 ( 15분 동안 쓴다 )
  static String memberName = "";         // 회원 이름
  static bool frozen = false;            // 내 계좌가 동결됐는지
  static bool submitted = false;         // 소명서류를 냈는지

  // 지금 시각 ( 예시 상태에서는 원본 화면의 날짜를 쓴다 )
  static DateTime now() {
    return isExample ? Sample.now : DateTime.now();
  }

  // 로그아웃 : 로그인한 동안 기억한 값을 지운다 ( 기기 번호는 남겨서 다음에도 간편비밀번호로 로그인한다 )
  static void clear() {
    accessToken = "";
    memberName = "";
    frozen = false;
    submitted = false;
  }
}
