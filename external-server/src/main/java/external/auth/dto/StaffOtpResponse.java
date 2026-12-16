package external.auth.dto;

// 서버1 → 직원 웹: 로그인 성공 (토큰은 여기 말고 쿠키로 감)
public record StaffOtpResponse(
        String name,                     // 직원 이름 (화면 머리에 "김하늘 님")
        String role                      // 직급 "사원" 또는 "팀장" (화면에서 결재 메뉴 보일지 정함)
) {
}