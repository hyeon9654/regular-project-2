package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

import external.market.model.dto.IndicatorDto;
import external.market.model.dto.MessageDto;
import external.market.model.dto.PredictionDto;
import external.market.model.dto.ReplyDto;
import external.market.model.dto.RequestDto;
import external.market.model.entity.MessageEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/*
    서버3 시황 Redis 요청 답하기 시험 ( DB , Gemini 대신 mock , 12-14 옛 InternalControllerTest 를 옮김 )
    요청 { type , body } 을 넣고 답 { status , body } 을 본다 ( body 는 JSON 글자 )
*/

class MarketRequestServiceTest {

    private static final LocalDateTime SEVEN5 = LocalDateTime.of( 2026 , 12 , 9 , 7 , 5 );     // 12월 9일 ( 수 ) 7시 5분 회차
    private static final LocalDateTime START = LocalDateTime.of( 2026 , 12 , 8 , 7 , 0 );      // 앞 거래일 7시

    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final GeminiService geminiService = mock( GeminiService.class );
    private final PredictionService predictionService = mock( PredictionService.class );
    private final IndicatorService indicatorService = mock( IndicatorService.class );
    private final JsonMapper jsonMapper = JsonMapper.builder().findAndAddModules().build();
    private final IssueService issueService = new IssueService( mock( RunRepository.class ) , mock( IssueRepository.class ) ,
            mock( CitationRepository.class ) , messageRepository , telegramService , mock( MarketJobService.class ) );
    private final MarketRequestService marketRequestService = new MarketRequestService( issueService , geminiService ,
            predictionService , indicatorService , jsonMapper );

//  요청 하나 보내고 답 받기
    private ReplyDto handle( String type , String body ){
        return marketRequestService.handle( RequestDto.builder().id( "r1" ).type( type ).body( body ).build() );
    }

//  답 내용 ( JSON 글자 ) ==>> 읽을 수 있는 나무 모양 ( JsonNode : JSON 을 칸 이름 , 번호로 꺼내 볼 수 있는 객체 )
    private JsonNode body( ReplyDto replyDto ){
        return jsonMapper.readTree( replyDto.getBody() );
    }

//  DB 에 있는 글 한 개
    private MessageEntity message( long messageId , long channelId , String body , LocalDateTime postedAt ){
        return MessageEntity.builder()
                .messageId( messageId ).channelId( channelId ).runId( 3L )
                .sourceKey( "channel/" + messageId ).body( body ).postedAt( postedAt )
                .build();
    }

    @Test
    @DisplayName ("묶을 글은 텔레그램 수집과 같은 범위 ( 앞 거래일 7시부터 회차 시각 앞까지 ) 의 글을 원문 번호와 함께 준다")
    void findMessages(){
        when( telegramService.issueSince( SEVEN5 ) ).thenReturn( START );
        when( messageRepository.findByPostedAtGreaterThanEqualAndPostedAtLessThanOrderByPostedAtAsc( START , SEVEN5 ) ).thenReturn( List.of(
                message( 15L , 2L , "미 10년물 금리 4.4% 재돌파, 성장주 부담" , LocalDateTime.of( 2026 , 12 , 8 , 7 , 14 , 37 ) ) ,
                message( 16L , 5L , "반도체 장비 수출 통제 강화" , LocalDateTime.of( 2026 , 12 , 8 , 9 , 2 ) ) ) );

        ReplyDto replyDto = handle( "messages" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" }" );

        assertEquals( 200 , replyDto.getStatus() );
        JsonNode messages = body( replyDto );
        assertEquals( 2 , messages.size() );
        assertEquals( 15 , messages.get( 0 ).get( "messageId" ).asInt() );
        assertEquals( 2 , messages.get( 0 ).get( "channelId" ).asInt() );
        assertEquals( "미 10년물 금리 4.4% 재돌파, 성장주 부담" , messages.get( 0 ).get( "body" ).asString() );
        assertEquals( "2026-12-08T07:14:37" , messages.get( 0 ).get( "postedAt" ).asString() );
        assertEquals( 16 , messages.get( 1 ).get( "messageId" ).asInt() );
    }

    @Test
    @DisplayName ("회차 시각이 없거나 모양이 틀리거나 , 내용이 JSON 이 아니거나 , 모르는 할 일이면 400")
    void badRequest(){
        assertEquals( 400 , handle( "messages" , "{ \"scheduledFor\" : \"12.09 07:05\" }" ).getStatus() );
        assertEquals( 400 , handle( "messages" , "{ }" ).getStatus() );
        assertEquals( 400 , handle( "messages" , "깨진 글" ).getStatus() );
        assertEquals( 400 , handle( "delete-all" , "{ }" ).getStatus() );
        assertEquals( 400 , handle( null , null ).getStatus() );
        assertNull( handle( "messages" , "{ }" ).getBody() );
        verifyNoInteractions( messageRepository );
    }

    @Test
    @DisplayName ("임베딩은 서버1 이 Gemini 를 대신 불러 벡터 목록을 준다 , 키가 없으면 503 , 무료 한도에 걸리면 429 , 그 밖의 오류는 502")
    void embed(){
        String json = "{ \"texts\" : [ \"금리 반등\" , \"반도체 수출\" ] }";

    //  1. 키 없음 ==>> 503 , Gemini 를 부르지 않는다
        assertEquals( 503 , handle( "embeddings" , json ).getStatus() );
        verify( geminiService , never() ).embed( anyList() );

    //  2. 키 있음 ==>> 보낸 순서대로 벡터 목록
        when( geminiService.hasKey() ).thenReturn( true );
        when( geminiService.embed( List.of( "금리 반등" , "반도체 수출" ) ) ).thenReturn( List.of( List.of( 0.1 , 0.2 ) , List.of( 0.3 , 0.4 ) ) );
        ReplyDto replyDto = handle( "embeddings" , json );
        assertEquals( 200 , replyDto.getStatus() );
        assertEquals( 2 , body( replyDto ).size() );
        assertEquals( 0.3 , body( replyDto ).get( 1 ).get( 0 ).asDouble() );

    //  3. Gemini 무료 한도 초과 ==>> 429 를 그대로 알린다 ( 서버3 시황 이 1분 기다렸다 다시 묻는다 )
    //     doThrow( 오류 ).when( mock ).메소드( ) : 오류를 던지게 다시 정할 때 쓴다
        doThrow( new HttpClientErrorException( HttpStatus.TOO_MANY_REQUESTS ) ).when( geminiService ).embed( anyList() );
        assertEquals( 429 , handle( "embeddings" , json ).getStatus() );

    //  4. 그 밖의 Gemini 오류 ( 키가 틀림 400 등 ) ==>> 502
        doThrow( new HttpClientErrorException( HttpStatus.BAD_REQUEST ) ).when( geminiService ).embed( anyList() );
        assertEquals( 502 , handle( "embeddings" , json ).getStatus() );
    }

    @Test
    @DisplayName ("임베딩할 글이 없거나 100개를 넘으면 400")
    void embedBadTexts(){
        when( geminiService.hasKey() ).thenReturn( true );

    //  글 101개
        List<String> texts = new ArrayList<>();
        for( int i = 0 ; i < 101 ; i++ ){ texts.add( "\"글" + i + "\"" ); }

        assertEquals( 400 , handle( "embeddings" , "{ \"texts\" : [ ] }" ).getStatus() );
        assertEquals( 400 , handle( "embeddings" , "{ }" ).getStatus() );
        assertEquals( 400 , handle( "embeddings" , "{ \"texts\" : [ " + String.join( " , " , texts ) + " ] }" ).getStatus() );
        verify( geminiService , never() ).embed( anyList() );
    }

    @Test
    @DisplayName ("질문은 Gemini 답 글자를 { text } 로 돌려주고 , 질문이나 답 모양이 없으면 400")
    void ask(){
        when( geminiService.hasKey() ).thenReturn( true );
        when( geminiService.ask( eq( "이슈 제목을 지어 줘" ) , anyMap() ) ).thenReturn( "{\"issues\":[]}" );

        ReplyDto replyDto = handle( "answers" , "{ \"prompt\" : \"이슈 제목을 지어 줘\" , \"schema\" : { \"type\" : \"OBJECT\" } }" );
        assertEquals( 200 , replyDto.getStatus() );
        assertEquals( "{\"issues\":[]}" , body( replyDto ).get( "text" ).asString() );

        assertEquals( 400 , handle( "answers" , "{ \"prompt\" : \"이슈 제목을 지어 줘\" }" ).getStatus() );
        assertEquals( 400 , handle( "answers" , "{ \"schema\" : { \"type\" : \"OBJECT\" } }" ).getStatus() );
    }

    @Test
    @DisplayName ("도구 대화 : 모델의 답 한 칸을 { content } 로 , 대화가 없으면 400 , 키가 없으면 503 , 한도 초과는 429")
    void chat(){
        String json = "{ \"system\" : \"시황 도우미\" , \"contents\" : [ { \"role\" : \"user\" , \"parts\" : [ { \"text\" : \"오늘 이슈\" } ] } ] , \"tools\" : [ ] }";

        assertEquals( 503 , handle( "chat" , json ).getStatus() );

        when( geminiService.hasKey() ).thenReturn( true );
        assertEquals( 400 , handle( "chat" , "{ \"system\" : \"시황 도우미\" , \"contents\" : [ ] }" ).getStatus() );

        when( geminiService.chat( any() , any() , any() ) ).thenReturn( Map.of( "role" , "model" , "parts" , List.of( Map.of( "functionCall" , Map.of( "name" , "find_issues" ) ) ) ) );
        ReplyDto replyDto = handle( "chat" , json );
        assertEquals( 200 , replyDto.getStatus() );
        assertEquals( "find_issues" , body( replyDto ).get( "content" ).get( "parts" ).get( 0 ).get( "functionCall" ).get( "name" ).asString() );

        when( geminiService.chat( any() , any() , any() ) ).thenThrow( HttpClientErrorException.create( HttpStatus.TOO_MANY_REQUESTS , "한도" , null , null , null ) );
        assertEquals( 429 , handle( "chat" , json ).getStatus() );
    }

    @Test
    @DisplayName ("AI 피드백 대상 , AI 도우미 도구 자료 ( 이슈 , 시장 값 , 그 사람 최근 예측 ) , DB 오류는 500")
    void data(){
        when( predictionService.findPending() ).thenReturn( List.of( PredictionDto.builder().predictionId( 3L ).build() ) );
        assertEquals( 3 , body( handle( "feedback-targets" , null ) ).get( 0 ).get( "predictionId" ).asInt() );

    //  12-15 후속 글 후보 : 대상일을 받아 그 범위 글 , 대상일이 없거나 모양이 틀리면 400
        when( predictionService.findFollowMessages( LocalDate.of( 2026 , 12 , 10 ) ) )
                .thenReturn( List.of( MessageDto.builder().messageId( 812L ).sourceKey( "eqmirae/9001" ).build() ) );
        assertEquals( "eqmirae/9001" , body( handle( "feedback-messages" , "{ \"targetDate\" : \"2026-12-10\" }" ) ).get( 0 ).get( "sourceKey" ).asString() );
        assertEquals( 400 , handle( "feedback-messages" , "{ }" ).getStatus() );
        assertEquals( 400 , handle( "feedback-messages" , "{ \"targetDate\" : \"12월 10일\" }" ).getStatus() );

        when( indicatorService.findRecent() ).thenReturn( List.of( IndicatorDto.builder().code( "KOSPI" ).build() ) );
        assertEquals( "KOSPI" , body( handle( "indicators" , "{ }" ) ).get( 0 ).get( "code" ).asString() );

        when( predictionService.findRecent( 1L ) ).thenReturn( List.of( PredictionDto.builder().predictionId( 3L ).build() ) );
        assertEquals( 3 , body( handle( "predictions" , "{ \"userId\" : 1 }" ) ).get( 0 ).get( "predictionId" ).asInt() );
        assertEquals( 400 , handle( "predictions" , "{ }" ).getStatus() );

        ReplyDto issues = handle( "issues" , "{ }" );
        assertEquals( 200 , issues.getStatus() );
        assertTrue( body( issues ).get( "issues" ).isEmpty() );

        when( indicatorService.findRecent() ).thenThrow( new RuntimeException( "DB 연결 실패" ) );
        assertEquals( 500 , handle( "indicators" , "{ }" ).getStatus() );
    }
}
