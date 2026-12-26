import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";
import "member_api.dart";

// 로그인과 회원가입
class AuthApi {
  final Client connection;
  AuthApi({Client? connection}) : connection = connection ?? client;

  // 1. 간편비밀번호 로그인 ( M1 ) : POST /api/auth/customer/login
  //    오류 : DEVICE_NOT_REGISTERED , PIN_LOCKED , PIN_MISMATCH
  Future<void> login( String pin ) async {
    Session.clear();
    final attemptEpoch = Session.authEpoch;
    if( joinExample ){
      Session.accessToken = "example";
      Session.memberName = Sample.memberName;
      return;
    }
    final dynamic data = await connection.post( "/api/auth/customer/login", { "deviceUuid": Session.deviceUuid, "pin": pin } );
    if (attemptEpoch != Session.authEpoch) throw ApiError('SESSION_CHANGED', '인증 상태가 변경되었습니다');
    final token = data is Map ? data["accessToken"] : null;
    if( token is! String || token.trim().isEmpty ){
      throw ApiError( "INVALID_RESPONSE", "로그인 응답을 확인할 수 없어요. 잠시 뒤 다시 시도해 주세요." );
    }
    Session.accessToken = token;
    final loginEpoch = Session.authEpoch;
    try {
      await MemberApi(connection: connection).readMyInfo();
      if (loginEpoch != Session.authEpoch) throw ApiError('SESSION_CHANGED', '인증 상태가 변경되었습니다');
    } on ApiError {
      if (loginEpoch == Session.authEpoch) Session.clear();
      rethrow;
    }
    // 서버에서 등록 기기와 PIN을 모두 확인한 뒤에만 다음 시작 화면을 바꾼다.
    if( !Session.joined ){ await Session.setJoined( true ); }
    if (loginEpoch != Session.authEpoch) throw ApiError('SESSION_CHANGED', '인증 상태가 변경되었습니다');
  }

  // 2. 가입 인증번호 받기 ( M7 , M8 다시 받기 ) : POST /api/auth/customer/signup/otp
  //    오류 : ALREADY_SIGNED_UP , RESEND_TOO_SOON
  Future<void> sendSignupOtp( String phone ) async {
    if( joinExample ){ return; }
    await client.post( "/api/auth/customer/signup/otp", { "phone": phone } );
  }

  // 3. 가입 인증번호 확인 ( M8 ) : POST /api/auth/customer/signup/otp/check
  //    오류 : CODE_NOT_FOUND , TOO_MANY_FAILS , CODE_WRONG
  Future<void> checkSignupOtp( String phone, String code ) async {
    if( joinExample ){ return; }
    await client.post( "/api/auth/customer/signup/otp/check", { "phone": phone, "code": code } );
  }

  // 4. 가입 ( M9 ) : POST /api/auth/customer/signup → 201 { memberNo }
  //    이 휴대폰의 기기 번호를 같이 보내서 , 다음부터 간편비밀번호로 로그인한다
  //    오류 : OTP_NOT_DONE ( 문자 인증 10분 지남 ) , ALREADY_SIGNED_UP , DEVICE_TAKEN , LEDGER_DOWN
  Future<void> signup( SignupForm form ) async {
    Session.memberName = form.name;
    if( !joinExample ){ await sendSignup( form ); }
    await Session.setJoined( true );          // 다음부터 앱을 켜면 바로 간편비밀번호 로그인
  }

  Future<void> sendSignup( SignupForm form ) async {
    await client.post( "/api/auth/customer/signup", {
      "name": form.name,
      "birthDate": form.birth.replaceAll( ".", "-" ),        // 1990.05.14 → 1990-05-14 ( 서버가 받는 모양 )
      "phone": form.phone,
      "email": form.email.isEmpty ? null : form.email,      // 안 적었으면 보내지 않는다
      "address": form.address,
      "pin": form.pin,
      "deviceUuid": Session.deviceUuid,
    } );
  }

  // 5. 아이디 로그인 ( M2 ) : 맞으면 새 기기 등록용 인증번호를 보낸다. 돌려주는 값은 번호를 가린 휴대폰 번호
  Future<String> loginById( String loginId, String password ) async {
    if( joinExample ){ return "010-****-5678"; }
    throw ApiError( "AUTH_NOT_AVAILABLE", "새 기기 등록은 아직 지원하지 않아요. 가입했던 브라우저나 앱에서 로그인해 주세요." );
  }

  // 6. 본인인증 번호 보내기 ( M3 , 쓰임 : 새 기기 등록 , 간편비밀번호 재설정 , 비밀번호 찾기 )
  Future<String> sendOtp( String purpose ) async {
    if( joinExample ){ return purpose == "비밀번호 찾기" ? "가입한 이메일" : "010-****-5678"; }
    throw ApiError( "AUTH_NOT_AVAILABLE", "기존 회원 본인인증은 아직 지원하지 않아요." );
  }

  // 7. 본인인증 번호 확인 ( M3 )
  Future<void> checkOtp( String purpose, String code ) async {
    if( joinExample ){ return; }
    throw ApiError( "AUTH_NOT_AVAILABLE", "기존 회원 본인인증은 아직 지원하지 않아요." );
  }

  // 8. 간편비밀번호 다시 정하기 ( M1 간편비밀번호 재설정 )
  Future<void> resetPin( String pin ) async {
    if( joinExample ){ return; }
    throw ApiError( "AUTH_NOT_AVAILABLE", "간편비밀번호 재설정은 아직 지원하지 않아요." );
  }

  Future<String> startDeviceEnrollment( String phone ) async {
    final data = await client.post( "/api/auth/customer/device-enrollment/start", {
      "phone": phone,
      "deviceUuid": Session.deviceUuid,
    } );
    final challenge = data is Map ? data["challengeId"] : null;
    if( challenge is! String || challenge.isEmpty ){
      throw ApiError( "INVALID_RESPONSE", "인증 요청을 확인할 수 없어요. 다시 시도해 주세요." );
    }
    return challenge;
  }

  Future<void> completeDeviceEnrollment( String phone, String challengeId, String code, String pin ) async {
    await client.post( "/api/auth/customer/device-enrollment/complete", {
      "phone": phone,
      "deviceUuid": Session.deviceUuid,
      "challengeId": challengeId,
      "code": code,
      "pin": pin,
    } );
  }

  // 9. 로그아웃 : 서버1 에 로그아웃 API 가 아직 없어서 앱이 기억한 토큰과 회원 정보만 지운다
  //    토큰은 휴대폰 메모리에만 있어서 지우면 앱에서 더 쓸 수 없다 ( 서버에서도 바로 막으려면 팀이 API 를 정한다 )
  void logout() {
    Session.clear();
  }
}

final AuthApi authApi = AuthApi();
