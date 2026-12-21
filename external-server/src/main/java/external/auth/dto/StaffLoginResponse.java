package external.auth.dto;

// 서버1 → 직원 웹: 1단계 답
//   일반 직원: 인증번호를 보냈다 (phone, seconds), staff는 null
//   체험 계정: 문자 없이 로그인 끝 (staff에 이름·직급, 토큰은 쿠키로)
public record StaffLoginResponse(
        String phone,                    // 가린 번호 (010-****-4412)
        long seconds,                    // 인증번호 유효 시간(초), 화면 타이머용 (180)
        StaffOtpResponse staff           // 로그인이 끝났으면 이름·직급, 아니면 null
) {

    // 인증번호를 보냈다는 답
    public static StaffLoginResponse sent(String phone, long seconds) {
        return new StaffLoginResponse(phone, seconds, null);
    }

    // 문자 없이 로그인이 끝났다는 답 (체험 계정)
    public static StaffLoginResponse done(StaffOtpResponse staff) {
        return new StaffLoginResponse(null, 0, staff);
    }
}
