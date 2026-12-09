package external.market.model.dto;

import java.util.List;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    서버4 ( 시황 ) 가 서버1 에 부탁하는 Gemini 일 ( 서버4 는 인터넷과 키가 없어서 서버1 이 키를 붙여 대신 부른다 )

    [1] 임베딩 : 보내는 값 { texts }            ==>> 받는 값 [ [ 숫자 768개 ] , ... ]
    [2] 질문   : 보내는 값 { prompt , schema }  ==>> 받는 값 { text } ( Gemini 답 , JSON 모양 글자 그대로 )
    schema 는 답의 모양 ( Gemini responseSchema ) 이라 칸이 정해져 있지 않아서 Map 으로 받는다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class AiDto {

    private List<String> texts;             // 임베딩할 글 목록 ( 한 번에 100개까지 )
    private String prompt;                  // 질문
    private Map<String,Object> schema;      // 답의 모양
    private String text;                    // Gemini 답

}
