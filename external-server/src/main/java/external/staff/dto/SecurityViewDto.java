package external.staff.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    S12 접속 기록 · 감사 로그 답 ( 직원 웹 data/staffData.js 의 security 예시와 같은 모양 , PC 목록은 /api/staff/pcs 가 따로 준다 )
*/
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class SecurityViewDto {
    private String accessDate;                  // 보여 주는 날 ( 11.26 )
    private List<AccessRowDto> access;          // 직원 접속 기록 ( 로그인 · 로그아웃 )
    private List<AuditRowDto> audits;           // 그날 감사 로그 전부 ( 최근 것부터 100줄 )
}
