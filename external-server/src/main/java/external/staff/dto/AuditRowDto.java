package external.staff.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    감사 로그 한 줄 ( DB1 audit , 누가 · 언제 · 무엇을 )
*/
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class AuditRowDto {
    private String time;                        // 11.26 16:10
    private String who;                         // 직원 이름 , 고객이면 회원 , 둘 다 아니면 -
    private String action;                      // 한 일 ( 보고서 결재 , 소명 제출 ... )
    private String target;                      // 대상 번호 ( 없으면 - )
    private String error;                       // 실패 이유 에러 코드 ( 성공이면 빈 글 )
}
