package external.market.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    서버1 이 Redis 답 자리 ( ai:market:reply:요청번호 ) 에 넣는 답 한 줄

    [1] 원장 큐의 QueueReply ( external.queue ) 와 같은 생각 : 상태 번호 + 내용 ( JSON 글자 )
        예 ) { "status" : 200 , "body" : "[ { \"messageId\" : 1 , ... } ]" }
    [2] status 는 HTTP 와 같은 뜻 : 200 성공 , 400 요청 모양이 틀림 , 429 Gemini 무료 한도 , 500 서버1 오류 , 502 Gemini 오류 , 503 Gemini 키 없음
        서버3 시황 은 429 , 502 면 1분 기다렸다 다시 묻는다 ( HTTP 로 주고받을 때와 같은 규칙 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReplyDto {

    private Integer status;                 // 결과 상태 번호
    private String body;                    // 성공했을 때 내용 ( JSON 글자 ) , 실패면 null

}
