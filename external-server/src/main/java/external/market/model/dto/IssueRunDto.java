package external.market.model.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    이슈 묶기 결과 ( 서버4 가 묶기를 마치고 서버1 에 보내는 것 )
    { scheduledFor : "2026-12-09T07:05:00" , status : "성공" , issues : [ 이슈 ... ] }

    status
        성공      : 이슈를 하나 이상 묶음
        자료 없음 : 묶을 글이 없음 ( issues 는 빈 목록 )
        실패      : 임베딩 실패 등 ( issues 는 빈 목록 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class IssueRunDto {

    private LocalDateTime scheduledFor;     // 회차 시각 ( 서버1 이 묶기를 부탁할 때 보낸 값 그대로 )
    private String status;                  // 결과
    private List<IssueDto> issues;          // 순위 순서의 이슈 목록

}
