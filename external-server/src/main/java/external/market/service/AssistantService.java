package external.market.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import external.market.InternalToken;
import external.market.model.dto.AssistantDto;
import external.market.model.dto.ChatDto;

import lombok.RequiredArgsConstructor;

/*
    AI 도우미 ( T4 ) : 직원 질문을 서버3 시황의 AI 에이전트에 넘기고 답을 돌려준다

    [1] 에이전트는 서버3 에 있다 ( LangGraph ) , 질문을 보고 도구를 골라 서버1 내부 API 로 자료를 가져온 뒤 Gemini 로 답을 만든다
        도구 : 이슈 찾기 , 시장 값 보기 , 내 예측과 피드백 , 채점 규칙
    [2] 서버3 이 Gemini 를 여러 번 부를 수 있어서 답을 2분까지 기다린다 ( geminiClient )
    [3] 대화는 저장하지 않는다 ( 직원 웹이 지금까지 대화를 매번 함께 보낸다 )
*/

@Service
@RequiredArgsConstructor
public class AssistantService {

//  대화 줄 수 , 한 줄 길이 한계 ( 직원 질문은 화면에서 1000자까지 , AI 답은 더 길 수 있다 )
    private static final int LINE_MAX = 20;
    private static final int TEXT_MAX = 4000;

    private final RestClient geminiClient;              // MarketConfig 의 geminiClient ( 답을 2분까지 기다린다 )

//  서버3 시황 주소 , 토큰 ( IssueService 와 같은 설정 )
    @Value ("${market.server3.url:}")
    private String server3Url;

    @Value ("${market.server3.token:}")
    private String server3Token;


//  [1] 서버3 연결 설정이 있는지
    public boolean hasServer3(){
        boolean hasUrl = server3Url != null && server3Url.isBlank() == false;
        boolean hasToken = server3Token != null && server3Token.isBlank() == false;
        return hasUrl && hasToken;
    }


//  [2] 질문 모양 확인 ( 1 ~ 20줄 , 줄마다 me 또는 ai 와 4000자 이하 글 , 맨 끝은 직원 질문 )
    public boolean check( AssistantDto assistantDto ){
        if( assistantDto == null || assistantDto.getMessages() == null ){ return false; }
        List<ChatDto> messages = assistantDto.getMessages();
        if( messages.isEmpty() || messages.size() > LINE_MAX ){ return false; }
        for( ChatDto chatDto : messages ){
            if( chatDto == null || ( "me".equals( chatDto.getWho() ) == false && "ai".equals( chatDto.getWho() ) == false ) ){ return false; }
            if( chatDto.getText() == null || chatDto.getText().isBlank() || chatDto.getText().length() > TEXT_MAX ){ return false; }
        }
        return "me".equals( messages.get( messages.size() - 1 ).getWho() );
    }


//  [3] 서버3 에 묻기 ( 서버3 이 꺼져 있거나 답하지 못하면 RestClientException )
    public AssistantDto ask( Long userId , AssistantDto assistantDto ){
        AssistantDto request = AssistantDto.builder()
                .userId( userId )
                .messages( assistantDto.getMessages() )
                .build();
        return geminiClient.post()
                .uri( server3Url + "/market/assistant" )
                .header( InternalToken.HEADER , server3Token )
                .contentType( MediaType.APPLICATION_JSON )
                .body( request )
                .retrieve()
                .body( AssistantDto.class );
    }
}
