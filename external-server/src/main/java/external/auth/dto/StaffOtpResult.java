package external.auth.dto;

// 서비스 → 컨트롤러 (밖으로 안 나감): 토큰은 쿠키로, body는 본문으로 보내려고 나눠 담음
public record StaffOtpResult(
        String accessToken,              // 쿠키에 담을 토큰
        StaffOtpResponse body            // 본문으로 보낼 이름·직급
) {
}