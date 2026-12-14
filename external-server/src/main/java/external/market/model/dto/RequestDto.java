package external.market.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    서버3 시황 이 Redis 요청 줄 ( ai:market:requests ) 에 넣는 요청 한 줄

    [1] 원장 큐의 QueueMessage ( external.queue ) 와 같은 모양 : 요청 번호 , 할 일 , 내용 ( JSON 글자 ) , 마감
        예 ) { "id" : "3f2a..." , "type" : "messages" , "body" : "{\"scheduledFor\":\"2026-12-14T07:05:00\"}" , "deadline" : 1797400000000 }
    [2] 서버1 은 답을 ai:market:reply:요청번호 에 넣는다 ( ReplyDto )
    [3] 마감 ( 밀리초 ) 이 지난 요청은 서버3 이 이미 기다리기를 그만뒀으므로 처리하지 않고 버린다
    deadline 을 long 이 아니라 Long 으로 둔 까닭 : JSON 에 칸이 빠져도 읽기 오류 없이 null 로 받으려고
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class RequestDto {

    private String id;                      // 요청 번호 ( 서버3 이 만든 UUID )
    private String type;                    // 할 일 ( messages , embeddings , answers , feedback-targets , chat , issues , indicators , predictions )
    private String body;                    // 내용 ( DTO 를 JSON 글자로 바꾼 것 , 없으면 빈 칸 )
    private Long deadline;                  // 마감 시각 ( 1970년부터 센 밀리초 )

}
