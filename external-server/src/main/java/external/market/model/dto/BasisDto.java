package external.market.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    근거 이슈 한 개와 그 이슈의 AI 평가
    [1] 줄 때 : T5 근거 이슈 평가 , 서버3 시황에 피드백 부탁할 때 ( 순서 , 이슈 제목 · 요약 , 평가 )
    [2] 받을 때 : 서버3 시황이 보낸 평가 ( issueId , fact , impact , reason 만 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class BasisDto {

    private Integer position;               // 순서 ( 1 이 핵심 )
    private Long issueId;                   // 이슈 번호
    private Integer ranking;                // 이슈 순위 ( 그 이슈가 묶인 회차에서 , T3 "이슈 1위" )
    private String title;                   // 이슈 제목
    private String summary;                 // 이슈 요약
    private String fact;                    // AI 평가 사실 : 일어남 , 안 일어남 , 알 수 없음 ( 평가 전에는 비어 있음 )
    private String impact;                  // AI 평가 영향 : 주원인 , 일부 , 무관
    private String reason;                  // AI 평가 이유
}
