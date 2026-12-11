package external.market.controller;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;

import external.market.model.dto.AiDto;
import external.market.model.dto.FeedbackDto;
import external.market.model.dto.IndicatorDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.MessageDto;
import external.market.model.dto.PredictionDto;
import external.market.service.FeedbackService;
import external.market.service.GeminiService;
import external.market.service.IndicatorService;
import external.market.service.IssueService;
import external.market.service.PredictionService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    서버3 시황 ( ai-server/market ) 이 부르는 내부 API

    [1] 주소는 /internal/market/... ( 직원 화면 주소 /api/staff/... 와 따로 둔다 )
        팀 SecurityConfig 는 이 주소를 로그인 없이 열어 두고 , 머리글 X-Market-Token 은 InternalToken 이 확인한다 ( 틀리면 401 )
        배포 때 Nginx ( 443 ) 는 /internal 을 넘기지 않고 , 서버3 시황 만 서버1 8080 에 닿게 한다
    [2] GET  /internal/market/messages?scheduledFor=2026-12-09T07:05:00 : 묶을 글
        POST /internal/market/ai/embeddings { texts }        : Gemini 임베딩 ( 서버1 이 대신 부름 )
        POST /internal/market/ai/answers { prompt , schema } : Gemini 질문 ( 서버1 이 대신 부름 )
        POST /internal/market/issues { scheduledFor , status , issues } : 묶은 결과 저장 ( 저장 오류도 false )
        GET  /internal/market/feedback : AI 피드백을 기다리는 예측
        POST /internal/market/feedback { scheduledFor , status , predictions } : AI 피드백 결과 저장 ( 저장 오류도 false )
        POST /internal/market/ai/chat { system , contents , tools } : Gemini 도구 대화 ( AI 도우미 에이전트 )
        GET  /internal/market/issues?runId=6 , /internal/market/indicators , /internal/market/predictions?userId=1 : AI 도우미 도구가 읽는 자료
    [3] ResponseEntity : 돌려줄 값과 상태 번호 ( 200 , 429 ... ) 를 함께 정할 때 쓴다
        Gemini 키가 없으면 503 , 한도에 걸리면 429 를 그대로 알려서 서버3 시황 이 1분 기다렸다 다시 부르게 한다 , 그 밖의 Gemini 오류는 502
*/

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping ("/internal/market")
public class InternalController {

    private final IssueService issueService;
    private final GeminiService geminiService;
    private final PredictionService predictionService;
    private final FeedbackService feedbackService;
    private final IndicatorService indicatorService;

//  GET /internal/market/messages?scheduledFor=2026-12-09T07:05:00 : 그 회차 범위의 글 ( 날짜 모양이 틀리면 400 )
    @GetMapping ("/messages")
    public List<MessageDto> findMessages( @RequestParam @DateTimeFormat( iso = DateTimeFormat.ISO.DATE_TIME ) LocalDateTime scheduledFor ){
        return issueService.findMessages( scheduledFor );
    }

//  POST /internal/market/ai/embeddings : 글 목록 ==>> 벡터 목록
    @PostMapping ("/ai/embeddings")
    public ResponseEntity<List<List<Double>>> embed( @RequestBody AiDto aiDto ){

    //  1. 글이 1 ~ 100개여야 한다 ( Gemini 가 한 번에 받는 수 )
        List<String> texts = aiDto.getTexts();
        if( texts == null || texts.isEmpty() || texts.size() > 100 ){ return ResponseEntity.badRequest().build(); }

    //  2. 키가 없으면 503
        if( geminiService.hasKey() == false ){ return ResponseEntity.status( HttpStatus.SERVICE_UNAVAILABLE ).build(); }

    //  3. Gemini 부르기
        try{
            return ResponseEntity.ok( geminiService.embed( texts ) );
        }catch( Exception e ){
            return ResponseEntity.status( failedStatus( e ) ).build();
        }
    }

//  POST /internal/market/ai/answers : 질문 ==>> { text }
    @PostMapping ("/ai/answers")
    public ResponseEntity<AiDto> ask( @RequestBody AiDto aiDto ){

    //  1. 질문과 답 모양이 있어야 한다
        if( aiDto.getPrompt() == null || aiDto.getPrompt().isBlank() || aiDto.getSchema() == null ){ return ResponseEntity.badRequest().build(); }

    //  2. 키가 없으면 503
        if( geminiService.hasKey() == false ){ return ResponseEntity.status( HttpStatus.SERVICE_UNAVAILABLE ).build(); }

    //  3. Gemini 부르기
        try{
            String text = geminiService.ask( aiDto.getPrompt() , aiDto.getSchema() );
            return ResponseEntity.ok( AiDto.builder().text( text ).build() );
        }catch( Exception e ){
            return ResponseEntity.status( failedStatus( e ) ).build();
        }
    }

//  POST /internal/market/issues : 묶은 결과 저장
    @PostMapping ("/issues")
    public boolean save( @RequestBody IssueRunDto issueRunDto ){
        try{
            return issueService.save( issueRunDto );
        }catch( Exception e ){
        //  DB 오류 ( 제목이 200자를 넘음 등 ) ==>> 저장한 것은 모두 되돌려졌다
            log.warn( "이슈 저장 실패 {}" , e.getClass().getSimpleName() );
            return false;
        }
    }

//  GET /internal/market/feedback : AI 피드백을 기다리는 예측 ( 그날 이슈 , 업종 등락률 포함 )
    @GetMapping ("/feedback")
    public List<PredictionDto> findPending(){
        return predictionService.findPending();
    }

//  POST /internal/market/feedback : AI 피드백 결과 저장
    @PostMapping ("/feedback")
    public boolean saveFeedback( @RequestBody FeedbackDto feedbackDto ){
        try{
            return feedbackService.save( feedbackDto );
        }catch( Exception e ){
        //  DB 오류 ==>> 저장한 것은 모두 되돌려졌다
            log.warn( "AI 피드백 저장 실패 {}" , e.getClass().getSimpleName() );
            return false;
        }
    }

//  POST /internal/market/ai/chat : 도구 대화 ==>> { content } ( 모델의 답 한 칸 )
    @PostMapping ("/ai/chat")
    public ResponseEntity<AiDto> chat( @RequestBody AiDto aiDto ){

    //  1. 안내와 대화가 있어야 한다
        if( aiDto.getSystem() == null || aiDto.getContents() == null || aiDto.getContents().isEmpty() ){ return ResponseEntity.badRequest().build(); }

    //  2. 키가 없으면 503
        if( geminiService.hasKey() == false ){ return ResponseEntity.status( HttpStatus.SERVICE_UNAVAILABLE ).build(); }

    //  3. Gemini 부르기
        try{
            return ResponseEntity.ok( AiDto.builder().content( geminiService.chat( aiDto.getSystem() , aiDto.getContents() , aiDto.getTools() ) ).build() );
        }catch( Exception e ){
            return ResponseEntity.status( failedStatus( e ) ).build();
        }
    }

//  GET /internal/market/issues?runId=6 : 이슈 Top 20 ( AI 도우미 이슈 찾기 , 회차를 빼면 가장 최근에 성공한 회차 )
    @GetMapping ("/issues")
    public IssueRunDto findRound( @RequestParam ( required = false ) Long runId ){
        return issueService.findRound( runId );
    }

//  GET /internal/market/indicators : 시장 값 ( AI 도우미 시장 값 보기 , T1 과 같은 값 )
    @GetMapping ("/indicators")
    public List<IndicatorDto> findIndicators(){
        return indicatorService.findRecent();
    }

//  GET /internal/market/predictions?userId=1 : 그 사람의 최근 예측 5개 ( AI 도우미 내 예측과 피드백 , 서버1 이 넘긴 userId )
    @GetMapping ("/predictions")
    public List<PredictionDto> findPredictions( @RequestParam Long userId ){
        return predictionService.findRecent( userId );
    }

//  Gemini 오류 ==>> 서버3 시황 에 알릴 상태 번호 ( 보낸 글이 섞이지 않게 오류 종류만 로그 )
    private HttpStatus failedStatus( Exception e ){
        if( e instanceof RestClientResponseException && ( (RestClientResponseException) e ).getStatusCode().value() == 429 ){
            return HttpStatus.TOO_MANY_REQUESTS;      // 429 : 무료 한도 초과
        }
        log.warn( "Gemini 부르기 실패 {}" , e.getClass().getSimpleName() );
        return HttpStatus.BAD_GATEWAY;                // 502 : 서버1 뒤의 Gemini 가 제대로 답하지 않음
    }

}
