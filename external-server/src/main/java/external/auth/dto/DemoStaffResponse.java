package external.auth.dto;

// 서버1 → 직원 웹 GET /api/auth/staff/demo: 로그인 화면 체험 버튼 하나
public record DemoStaffResponse(
        String employeeNo,               // 체험 계정 사번
        String role                      // 직급 "사원" 또는 "팀장" (버튼 글자에 씀)
) {
}
