package external.market.model.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    AI 도우미 질문과 답 ( T4 )
    [1] 직원 웹 ==>> 서버1 : { messages } ( 대화는 저장하지 않아 매번 처음부터 보낸다 , 맨 끝 줄이 이번 질문 )
    [2] 서버1 ==>> 서버3 시황 : { userId , messages } ( userId : 내 예측 도구가 누구 예측을 볼지 , 사번 · 이름은 보내지 않는다 )
    [3] 서버3 ==>> 서버1 ==>> 직원 웹 : { text , tools } ( 답 , 답하려고 쓴 도구 이름들 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class AssistantDto {

    private Long userId;                    // 시황 사용자 번호 ( 서버1 이 채운다 )
    private List<ChatDto> messages;         // 지금까지 대화 + 이번 질문
    private String text;                    // 답
    private List<String> tools;             // 답하려고 쓴 도구 ( 이슈 찾기 , 시장 값 보기 , 내 예측과 피드백 , 채점 규칙 )
}
