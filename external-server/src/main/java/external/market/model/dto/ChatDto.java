package external.market.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    AI 도우미 대화 한 줄 ( T4 , 예 : { "who" : "me" , "text" : "어제 내 예측에서 뭘 놓쳤어?" } )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChatDto {

    private String who;                     // 누가 : me 직원 , ai AI 도우미
    private String text;                    // 말
}
