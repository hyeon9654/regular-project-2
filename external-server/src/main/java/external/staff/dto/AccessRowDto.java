package external.staff.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    직원 접속 기록 한 줄 ( 감사 로그의 로그인 · 로그아웃 줄 )
*/
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccessRowDto {
    private String time;                        // 11.26 12:20
    private String who;                         // 직원 이름 ( 모르는 사번이면 - )
    private String pc;                          // PC 이름 ( 인증서가 없었으면 미등록 PC )
    private String type;                        // 접속 , 실패 , 종료
}
