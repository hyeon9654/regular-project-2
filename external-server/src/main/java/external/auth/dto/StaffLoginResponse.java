package external.auth.dto;

// 서버1 → 직원 웹: 인증번호를 보냈다는 답
public record StaffLoginResponse(
        String phone,                    // 가린 번호 (010-****-4412)
        long seconds                     // 인증번호 유효 시간(초), 화면 타이머용 (180)
) {
}