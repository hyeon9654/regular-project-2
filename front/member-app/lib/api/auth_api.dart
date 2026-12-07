import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";

// 로그인과 회원가입
class AuthApi {

  // 1. 간편비밀번호 로그인 ( M1 ) : POST /api/auth/customer/login
  //    오류 : DEVICE_NOT_REGISTERED , PIN_LOCKED , PIN_MISMATCH
  Future<void> login( String pin ) async {
    if( isExample ){
      Session.accessToken = "example";
      Session.memberName = Sample.memberName;
      return;
    }
    final dynamic data = await client.post( "/api/auth/customer/login", { "deviceUuid": Session.deviceUuid, "pin": pin } );
    Session.accessToken = data["accessToken"];
  }

  // 2. 가입 인증번호 받기 ( M7 , M8 다시 받기 ) : POST /api/auth/customer/signup/otp
  //    오류 : ALREADY_SIGNED_UP , RESEND_TOO_SOON
  Future<void> sendSignupOtp( String phone ) async {
    if( isExample ){ return; }
    await client.post( "/api/auth/customer/signup/otp", { "phone": phone } );
  }

  // 3. 가입 인증번호 확인 ( M8 ) : POST /api/auth/customer/signup/otp/check
  //    오류 : CODE_NOT_FOUND , TOO_MANY_FAILS , CODE_WRONG
  Future<void> checkSignupOtp( String phone, String code ) async {
    if( isExample ){ return; }
    await client.post( "/api/auth/customer/signup/otp/check", { "phone": phone, "code": code } );
  }

  // 4. 가입 ( M9 ) : 보낼 값의 이름이 정해지지 않았다
  Future<void> signup( SignupForm form ) async {
    if( isExample ){
      Session.memberName = form.name;
      return;
    }
    await client.post( "[경로 미정]", { } );
  }

  // 5. 아이디 로그인 ( M2 ) : 맞으면 새 기기 등록용 인증번호를 보낸다. 돌려주는 값은 번호를 가린 휴대폰 번호
  Future<String> loginById( String loginId, String password ) async {
    if( isExample ){ return "010-****-5678"; }
    final dynamic data = await client.post( "[경로 미정]", { } );
    return data;
  }

  // 6. 본인인증 번호 보내기 ( M3 , 쓰임 : 새 기기 등록 , 간편비밀번호 재설정 , 비밀번호 찾기 )
  Future<String> sendOtp( String purpose ) async {
    if( isExample ){ return purpose == "비밀번호 찾기" ? "가입한 이메일" : "010-****-5678"; }
    final dynamic data = await client.post( "[경로 미정]", { } );
    return data;
  }

  // 7. 본인인증 번호 확인 ( M3 )
  Future<void> checkOtp( String purpose, String code ) async {
    if( isExample ){ return; }
    await client.post( "[경로 미정]", { } );
  }

  // 8. 간편비밀번호 다시 정하기 ( M1 간편비밀번호 재설정 )
  Future<void> resetPin( String pin ) async {
    if( isExample ){ return; }
    await client.post( "[경로 미정]", { } );
  }

  // 9. 로그아웃 : 서버1 에 로그아웃 API 가 아직 없어서 앱이 기억한 토큰과 회원 정보만 지운다
  //    토큰은 휴대폰 메모리에만 있어서 지우면 앱에서 더 쓸 수 없다 ( 서버에서도 바로 막으려면 팀이 API 를 정한다 )
  void logout() {
    Session.clear();
  }
}

final AuthApi authApi = AuthApi();
