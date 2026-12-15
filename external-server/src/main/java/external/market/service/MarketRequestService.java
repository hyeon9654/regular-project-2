package external.market.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import external.market.model.dto.AiDto;
import external.market.model.dto.AssistantDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.PredictionDto;
import external.market.model.dto.ReplyDto;
import external.market.model.dto.RequestDto;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/*
    서버3 시황 이 Redis 로 묻는 것에 답하기 ( 12-14 /internal/market HTTP 주소를 Redis 요청으로 옮김 )

    [1] 할 일 ( type ) 마다 내용 ( body ) 과 답
        messages         { scheduledFor }               ==>> 그 회차 범위의 글                 ( 이슈 묶기 )
        embeddings       { texts }                      ==>> [ [ 숫자 768개 ] , ... ]           ( 이슈 묶기 , Gemini )
        answers          { prompt , schema }            ==>> { text }                          ( 이슈 묶기 , AI 피드백 , Gemini )
        feedback-targets { }                            ==>> AI 피드백을 기다리는 예측            ( AI 피드백 )
        feedback-messages { targetDate }                ==>> 대상일 9시부터 다음 거래일 7시 앞까지의 글 ( AI 피드백 후속 글 후보 , 12-15 )
        chat            { system , contents , tools }  ==>> { content }                       ( AI 도우미 , Gemini )
        issues           { runId }                      ==>> 이슈 Top 20 ( runId 가 없으면 가장 최근에 성공한 회차 ) ( AI 도우미 도구 )
        indicators       { }                            ==>> 시장 값                           ( AI 도우미 도구 )
        predictions      { userId }                     ==>> 그 직원의 최근 예측 5개             ( AI 도우미 도구 )
    [2] 답의 status 는 HTTP 와 같은 뜻 ( ReplyDto ) , Gemini 키가 없으면 503 , 무료 한도면 429 , 그 밖의 Gemini 오류는 502
    [3] 내용은 따로 DTO 를 만들지 않고 이미 있는 DTO 의 같은 이름 칸으로 읽는다
        scheduledFor , runId ==>> IssueRunDto , userId ==>> AssistantDto , targetDate ==>> PredictionDto , texts · prompt · schema · system · contents · tools ==>> AiDto
    [4] 결과 저장 ( 이슈 묶기 , AI 피드백 ) 은 여기 없다 ==>> 서버3 담당자 작업 큐의 결과 칸으로 오고 MarketJobResults 가 저장한다
    JsonMapper : JSON 글자 ↔ 자바 객체 ( readValue : 글자 ==>> 객체 , writeValueAsString : 객체 ==>> 글자 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class MarketRequestService {

    private final IssueService issueService;
    private final GeminiService geminiService;
    private final PredictionService predictionService;
    private final IndicatorService indicatorService;
    private final JsonMapper jsonMapper;


//  [1] 요청 하나에 답하기 ( 어떤 오류가 나도 답은 돌려준다 , 서버3 이 오래 기다리지 않게 )
    public ReplyDto handle( RequestDto requestDto ){

    //  1. 할 일과 내용 ( 내용이 없으면 빈 JSON )
        String type = requestDto.getType() == null ? "" : requestDto.getType();
        String body = requestDto.getBody() == null || requestDto.getBody().isBlank() ? "{}" : requestDto.getBody();

    //  2. 할 일마다 나누기
        try{
            switch( type ){
                case "messages" :           return messages( body );
                case "embeddings" :         return embed( body );
                case "answers" :            return ask( body );
                case "chat" :               return chat( body );
                case "feedback-targets" :   return reply( 200 , predictionService.findPending() );
                case "feedback-messages" :  return followMessages( body );
                case "issues" :             return reply( 200 , issueService.findRound( jsonMapper.readValue( body , IssueRunDto.class ).getRunId() ) );
                case "indicators" :         return reply( 200 , indicatorService.findRecent() );
                case "predictions" :        return predictions( body );
                default :                   return reply( 400 , null );
            }
        }catch( JacksonException e ){
        //  3. 내용이 JSON 모양이 아니거나 칸 타입이 다름 ( 예 : 날짜 모양이 틀림 ) ==>> 400
            return reply( 400 , null );
        }catch( Exception e ){
        //  4. DB 오류 같은 서버1 오류 ==>> 500 ( 보낸 글이 섞이지 않게 오류 종류만 로그 )
            log.warn( "시황 요청 처리 실패 {} {}" , type , e.getClass().getSimpleName() );
            return reply( 500 , null );
        }
    }


//  feedback-messages : 후속 글 후보 ( 대상일이 없으면 400 )
    private ReplyDto followMessages( String body ){
        LocalDate targetDate = jsonMapper.readValue( body , PredictionDto.class ).getTargetDate();
        if( targetDate == null ){ return reply( 400 , null ); }
        return reply( 200 , predictionService.findFollowMessages( targetDate ) );
    }


//  messages : 그 회차 범위의 글 ( 회차 시각이 없으면 400 )
    private ReplyDto messages( String body ){
        LocalDateTime scheduledFor = jsonMapper.readValue( body , IssueRunDto.class ).getScheduledFor();
        if( scheduledFor == null ){ return reply( 400 , null ); }
        return reply( 200 , issueService.findMessages( scheduledFor ) );
    }


//  embeddings : 글 목록 ==>> 벡터 목록
    private ReplyDto embed( String body ){

    //  1. 글이 1 ~ 100개여야 한다 ( Gemini 가 한 번에 받는 수 )
        List<String> texts = jsonMapper.readValue( body , AiDto.class ).getTexts();
        if( texts == null || texts.isEmpty() || texts.size() > 100 ){ return reply( 400 , null ); }

    //  2. 키가 없으면 503
        if( geminiService.hasKey() == false ){ return reply( 503 , null ); }

    //  3. Gemini 부르기
        try{
            return reply( 200 , geminiService.embed( texts ) );
        }catch( RuntimeException e ){
            return reply( failedStatus( e ) , null );
        }
    }


//  answers : 질문 ==>> { text }
    private ReplyDto ask( String body ){

    //  1. 질문과 답 모양이 있어야 한다
        AiDto aiDto = jsonMapper.readValue( body , AiDto.class );
        if( aiDto.getPrompt() == null || aiDto.getPrompt().isBlank() || aiDto.getSchema() == null ){ return reply( 400 , null ); }

    //  2. 키가 없으면 503
        if( geminiService.hasKey() == false ){ return reply( 503 , null ); }

    //  3. Gemini 부르기
        try{
            String text = geminiService.ask( aiDto.getPrompt() , aiDto.getSchema() );
            return reply( 200 , AiDto.builder().text( text ).build() );
        }catch( RuntimeException e ){
            return reply( failedStatus( e ) , null );
        }
    }


//  chat : 도구 대화 ==>> { content } ( 모델의 답 한 칸 )
    private ReplyDto chat( String body ){

    //  1. 안내와 대화가 있어야 한다
        AiDto aiDto = jsonMapper.readValue( body , AiDto.class );
        if( aiDto.getSystem() == null || aiDto.getContents() == null || aiDto.getContents().isEmpty() ){ return reply( 400 , null ); }

    //  2. 키가 없으면 503
        if( geminiService.hasKey() == false ){ return reply( 503 , null ); }

    //  3. Gemini 부르기
        try{
            return reply( 200 , AiDto.builder().content( geminiService.chat( aiDto.getSystem() , aiDto.getContents() , aiDto.getTools() ) ).build() );
        }catch( RuntimeException e ){
            return reply( failedStatus( e ) , null );
        }
    }


//  predictions : 그 직원의 최근 예측 5개 ( 직원 번호가 없으면 400 )
    private ReplyDto predictions( String body ){
        Long userId = jsonMapper.readValue( body , AssistantDto.class ).getUserId();
        if( userId == null ){ return reply( 400 , null ); }
        return reply( 200 , predictionService.findRecent( userId ) );
    }


//  답 만들기 ( 내용은 JSON 글자로 , 실패면 내용 없음 )
    private ReplyDto reply( int status , Object value ){
        String body = value == null ? null : jsonMapper.writeValueAsString( value );
        return ReplyDto.builder().status( status ).body( body ).build();
    }


//  Gemini 오류 ==>> 서버3 시황 에 알릴 상태 번호 ( 보낸 글이 섞이지 않게 오류 종류만 로그 )
    private int failedStatus( RuntimeException e ){
        if( e instanceof RestClientResponseException && ( (RestClientResponseException) e ).getStatusCode().value() == 429 ){
            return 429;                               // 무료 한도 초과
        }
        log.warn( "Gemini 부르기 실패 {}" , e.getClass().getSimpleName() );
        return 502;                                   // 서버1 뒤의 Gemini 가 제대로 답하지 않음
    }

}
