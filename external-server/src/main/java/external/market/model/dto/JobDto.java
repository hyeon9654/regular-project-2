package external.market.model.dto;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    서버3 시황 에 부탁하는 작업 ( 이슈 묶기 , AI 피드백 ) 의 보내는 값

    [1] 서버3 담당자의 작업 큐 ( external.ai.AiJobs ) 에 이 모양 그대로 JSON 으로 들어간다
        예 ) { "runId" : 42 , "scheduledFor" : "2026-12-14T07:05:00" , "submittedAt" : "2026-12-14T07:05:01" }
    [2] runId : 부탁할 때 미리 받아 둔 run 번호 ==>> 결과가 성공이든 실패든 이 번호로 run 한 줄을 남긴다
        결과를 저장하고 Redis 에서 지우기 전에 서버1 이 꺼져서 같은 결과를 두 번 받아도 같은 번호라 한 번만 들어간다
    [3] submittedAt : 부탁한 시각 ==>> 1시간이 넘도록 끝나지 않으면 ( 서버3 일꾼이 꺼져 있음 ) 실패로 남기고 지운다 ( MarketJobResults )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class JobDto {

    private Long runId;                     // 미리 받아 둔 run 번호
    private LocalDateTime scheduledFor;     // 회차 시각 ( 서버3 은 이 시각으로 묶을 글 , 기다리는 예측을 찾는다 )
    private LocalDateTime submittedAt;      // 부탁한 시각 ( 한국 )

}
