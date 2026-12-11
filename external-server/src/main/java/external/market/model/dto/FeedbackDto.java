package external.market.model.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    AI 피드백 회차 결과 ( 서버3 시황 ==>> 서버1 )
    예 ) { "scheduledFor" : "2026-12-14T08:40:00" , "status" : "성공" ,
          "predictions" : [ { "predictionId" : 3 , "feedback" : "..." , "basis" : [ { "issueId" : 4 , "fact" : "일어남" , "impact" : "주원인" , "reason" : "..." } ] } ] }
    성공이면 예측이 있어야 하고 , 자료 없음 ( 피드백할 예측이 없음 ) · 실패면 비어 있어야 한다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class FeedbackDto {

    private LocalDateTime scheduledFor;     // 회차 시각 ( 08:40 예약 , 다시 확인 , 다시 실행 )
    private String status;                  // 결과 : 성공 , 자료 없음 , 실패
    private List<PredictionDto> predictions;// 예측마다 피드백 글과 근거 이슈 평가
}
