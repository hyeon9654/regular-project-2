package external.market.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import external.market.InternalToken;
import external.market.model.dto.IndicatorDto;
import external.market.model.dto.PredictionDto;
import external.market.model.entity.CitationEntity;
import external.market.model.entity.IssueEntity;
import external.market.model.entity.MessageEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;
import external.market.service.FeedbackService;
import external.market.service.GeminiService;
import external.market.service.IndicatorService;
import external.market.service.PredictionService;
import external.market.service.IssueService;
import external.market.service.TelegramService;

/*
    서버3 시황 내부 API 시험 ( DB , Gemini 대신 mock , 토큰 문지기 InternalToken 은 진짜 )
    addInterceptors( ) : MockMvc 에도 MarketConfig 처럼 토큰 문지기를 끼운다
*/

class InternalControllerTest {

    private static final String TOKEN = "test-internal-token";
    private static final LocalDateTime SEVEN5 = LocalDateTime.of( 2026 , 12 , 9 , 7 , 5 );     // 12월 9일 ( 수 ) 7시 5분 회차
    private static final LocalDateTime START = LocalDateTime.of( 2026 , 12 , 8 , 7 , 0 );      // 앞 거래일 7시

    private final RunRepository runRepository = mock( RunRepository.class );
    private final IssueRepository issueRepository = mock( IssueRepository.class );
    private final CitationRepository citationRepository = mock( CitationRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final GeminiService geminiService = mock( GeminiService.class );
    private final PredictionService predictionService = mock( PredictionService.class );
    private final FeedbackService feedbackService = mock( FeedbackService.class );
    private final IndicatorService indicatorService = mock( IndicatorService.class );

    private MockMvc mockMvc;

    @BeforeEach
    void setUp(){
    //  1. 토큰 문지기 ( 시험에는 설정 파일이 없어서 @Value 대신 직접 넣는다 )
        InternalToken internalToken = new InternalToken();
        ReflectionTestUtils.setField( internalToken , "token" , TOKEN );

    //  2. 진짜 서비스 + mock 저장소 ( 서버3 시황 을 부르는 RestClient 는 이 시험에서 쓰지 않는다 )
        IssueService issueService = new IssueService( runRepository , issueRepository , citationRepository , messageRepository , telegramService , RestClient.create() );
        mockMvc = MockMvcBuilders.standaloneSetup( new InternalController( issueService , geminiService , predictionService , feedbackService , indicatorService ) )
                .addInterceptors( internalToken )
                .build();
    }

//  DB 에 있는 글 한 개
    private MessageEntity message( long messageId , long channelId , String body , LocalDateTime postedAt ){
        return MessageEntity.builder()
                .messageId( messageId ).channelId( channelId ).runId( 3L )
                .sourceKey( "channel/" + messageId ).body( body ).postedAt( postedAt )
                .build();
    }

//  토큰을 붙인 요청들
    private ResultActions messages( String scheduledFor ) throws Exception {
        return mockMvc.perform( get( "/internal/market/messages" ).param( "scheduledFor" , scheduledFor ).header( "X-Market-Token" , TOKEN ) );
    }

    private ResultActions postJson( String url , String json ) throws Exception {
        return mockMvc.perform( post( url ).header( "X-Market-Token" , TOKEN ).contentType( MediaType.APPLICATION_JSON ).content( json ) );
    }

    @Test
    @DisplayName ("토큰이 없거나 틀리면 401 이고 DB 도 Gemini 도 건드리지 않는다")
    void wrongToken() throws Exception {
        mockMvc.perform( get( "/internal/market/messages" ).param( "scheduledFor" , "2026-12-09T07:05:00" ) )
                .andExpect( status().isUnauthorized() );
        mockMvc.perform( get( "/internal/market/messages" ).param( "scheduledFor" , "2026-12-09T07:05:00" ).header( "X-Market-Token" , "wrong" ) )
                .andExpect( status().isUnauthorized() );
        mockMvc.perform( post( "/internal/market/ai/embeddings" ).header( "X-Market-Token" , "wrong" )
                        .contentType( MediaType.APPLICATION_JSON ).content( "{ \"texts\" : [ \"금리\" ] }" ) )
                .andExpect( status().isUnauthorized() );

        verifyNoInteractions( messageRepository , runRepository , geminiService );
    }

    @Test
    @DisplayName ("설정에 토큰이 비어 있으면 무엇을 보내도 막는다 ( 토큰을 안 넣은 컴퓨터는 문이 닫혀 있다 )")
    void closedWithoutSetting(){
        InternalToken closed = new InternalToken();
        assertFalse( closed.matches( TOKEN ) );            // 설정 없음 ( null )

        ReflectionTestUtils.setField( closed , "token" , "" );
        assertFalse( closed.matches( "" ) );               // 설정이 빈 글자
        assertFalse( closed.matches( null ) );
    }

    @Test
    @DisplayName ("묶을 글은 텔레그램 수집과 같은 범위 ( 앞 거래일 7시부터 회차 시각 앞까지 ) 의 글을 원문 번호와 함께 준다")
    void findMessages() throws Exception {
        when( telegramService.since( SEVEN5 ) ).thenReturn( START );
        when( messageRepository.findByPostedAtGreaterThanEqualAndPostedAtLessThanOrderByPostedAtAsc( START , SEVEN5 ) ).thenReturn( List.of(
                message( 15L , 2L , "미 10년물 금리 4.4% 재돌파, 성장주 부담" , LocalDateTime.of( 2026 , 12 , 8 , 7 , 14 , 37 ) ) ,
                message( 16L , 5L , "반도체 장비 수출 통제 강화" , LocalDateTime.of( 2026 , 12 , 8 , 9 , 2 ) ) ) );

        messages( "2026-12-09T07:05:00" )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].messageId" ).value( 15 ) )
                .andExpect( jsonPath( "$[0].channelId" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].body" ).value( "미 10년물 금리 4.4% 재돌파, 성장주 부담" ) )
                .andExpect( jsonPath( "$[0].postedAt" ).value( "2026-12-08T07:14:37" ) )
                .andExpect( jsonPath( "$[1].messageId" ).value( 16 ) );
    }

    @Test
    @DisplayName ("회차 시각 모양이 틀리면 400")
    void badScheduledFor() throws Exception {
        messages( "12.09 07:05" ).andExpect( status().isBadRequest() );
        verifyNoInteractions( messageRepository );
    }

    @Test
    @DisplayName ("임베딩은 서버1 이 Gemini 를 대신 불러 벡터 목록을 준다 , 키가 없으면 503 , 무료 한도에 걸리면 429 , 그 밖의 오류는 502")
    void embed() throws Exception {
        String json = "{ \"texts\" : [ \"금리 반등\" , \"반도체 수출\" ] }";

    //  1. 키 없음 ==>> 503 , Gemini 를 부르지 않는다
        postJson( "/internal/market/ai/embeddings" , json ).andExpect( status().isServiceUnavailable() );
        verify( geminiService , never() ).embed( anyList() );

    //  2. 키 있음 ==>> 보낸 순서대로 벡터 목록
        when( geminiService.hasKey() ).thenReturn( true );
        when( geminiService.embed( List.of( "금리 반등" , "반도체 수출" ) ) ).thenReturn( List.of( List.of( 0.1 , 0.2 ) , List.of( 0.3 , 0.4 ) ) );
        postJson( "/internal/market/ai/embeddings" , json )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[1][0]" ).value( 0.3 ) );

    //  3. Gemini 무료 한도 초과 ==>> 429 를 그대로 알린다 ( 서버3 시황 이 1분 기다렸다 다시 부른다 )
    //     doThrow( 오류 ).when( mock ).메소드( ) : 오류를 던지게 다시 정할 때 쓴다
    //     ( when( mock.메소드( ) ) 모양은 정하는 순간 메소드를 한 번 불러서 , 앞에서 정한 오류가 그때 터진다 )
        doThrow( new HttpClientErrorException( HttpStatus.TOO_MANY_REQUESTS ) ).when( geminiService ).embed( anyList() );
        postJson( "/internal/market/ai/embeddings" , json ).andExpect( status().isTooManyRequests() );

    //  4. 그 밖의 Gemini 오류 ( 키가 틀림 400 등 ) ==>> 502
        doThrow( new HttpClientErrorException( HttpStatus.BAD_REQUEST ) ).when( geminiService ).embed( anyList() );
        postJson( "/internal/market/ai/embeddings" , json ).andExpect( status().isBadGateway() );
    }

    @Test
    @DisplayName ("임베딩할 글이 없거나 100개를 넘으면 400")
    void embedBadTexts() throws Exception {
        when( geminiService.hasKey() ).thenReturn( true );

    //  글 101개
        List<String> texts = new ArrayList<>();
        for( int i = 0 ; i < 101 ; i++ ){ texts.add( "\"글" + i + "\"" ); }

        postJson( "/internal/market/ai/embeddings" , "{ \"texts\" : [ ] }" ).andExpect( status().isBadRequest() );
        postJson( "/internal/market/ai/embeddings" , "{ }" ).andExpect( status().isBadRequest() );
        postJson( "/internal/market/ai/embeddings" , "{ \"texts\" : [ " + String.join( " , " , texts ) + " ] }" ).andExpect( status().isBadRequest() );

        verify( geminiService , never() ).embed( anyList() );
    }

    @Test
    @DisplayName ("질문은 Gemini 답 글자를 { text } 로 돌려주고 , 질문이나 답 모양이 없으면 400")
    void ask() throws Exception {
        when( geminiService.hasKey() ).thenReturn( true );
        when( geminiService.ask( eq( "이슈 제목을 지어 줘" ) , anyMap() ) ).thenReturn( "{\"issues\":[]}" );

        postJson( "/internal/market/ai/answers" , "{ \"prompt\" : \"이슈 제목을 지어 줘\" , \"schema\" : { \"type\" : \"OBJECT\" } }" )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.text" ).value( "{\"issues\":[]}" ) );

        postJson( "/internal/market/ai/answers" , "{ \"prompt\" : \"이슈 제목을 지어 줘\" }" ).andExpect( status().isBadRequest() );
        postJson( "/internal/market/ai/answers" , "{ \"schema\" : { \"type\" : \"OBJECT\" } }" ).andExpect( status().isBadRequest() );
    }

    @Test
    @DisplayName ("묶은 결과를 회차 1줄 , 이슈 , 이슈-원문 연결로 저장한다 ( 한 이슈에 같은 글 번호가 두 번 와도 한 줄 )")
    void saveResult() throws Exception {
    //  1. 15 , 16 , 17 번 글이 DB 에 있다
        when( messageRepository.findAllById( anyIterable() ) ).thenReturn( List.of(
                message( 15L , 2L , "금리" , START ) , message( 16L , 5L , "금리" , START ) , message( 17L , 7L , "반도체" , START ) ) );

    //  2. 저장하면 번호가 정해진다 ( 회차 7 , 이슈 40 , 41 )
        when( runRepository.save( any( RunEntity.class ) ) ).thenReturn( RunEntity.builder().runId( 7L ).build() );
        when( issueRepository.save( any( IssueEntity.class ) ) ).thenReturn(
                IssueEntity.builder().issueId( 40L ).build() , IssueEntity.builder().issueId( 41L ).build() );

        String json = """
                { "scheduledFor" : "2026-12-09T07:05:00" , "status" : "성공" , "issues" : [
                  { "ranking" : 1 , "title" : "미 국채금리 반등, 성장주 부담" , "summary" : "미 10년물 금리가 4.4%를 다시 넘음." ,
                    "sectors" : "전기전자,IT 서비스" , "stocks" : null , "score" : 100 , "messageIds" : [ 15 , 16 , 15 ] } ,
                  { "ranking" : 2 , "title" : "반도체 장비 수출 통제" , "summary" : null ,
                    "sectors" : null , "stocks" : "삼성전자" , "score" : 62 , "messageIds" : [ 17 ] } ] }
                """;
        postJson( "/internal/market/issues" , json ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

    //  3. 회차 한 줄 : 이슈 묶기 , 7시 5분 , 성공
        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( runCaptor.capture() );
        assertEquals( "이슈 묶기" , runCaptor.getValue().getJob() );
        assertEquals( SEVEN5 , runCaptor.getValue().getScheduledFor() );
        assertEquals( "성공" , runCaptor.getValue().getStatus() );

    //  4. 이슈 두 줄 ( 회차 번호 7 을 함께 넣는다 )
        ArgumentCaptor<IssueEntity> issueCaptor = ArgumentCaptor.forClass( IssueEntity.class );
        verify( issueRepository , times( 2 ) ).save( issueCaptor.capture() );
        IssueEntity first = issueCaptor.getAllValues().get( 0 );
        assertEquals( 7L , first.getRunId() );
        assertEquals( 1 , first.getRanking() );
        assertEquals( "미 국채금리 반등, 성장주 부담" , first.getTitle() );
        assertEquals( "전기전자,IT 서비스" , first.getSectors() );
        assertNull( first.getStocks() );
        assertEquals( 100 , first.getScore() );

    //  5. 이슈-원문 연결 세 줄 : 40-15 , 40-16 , 41-17 ( 40-15 는 한 번만 )
        ArgumentCaptor<CitationEntity> citationCaptor = ArgumentCaptor.forClass( CitationEntity.class );
        verify( citationRepository , times( 3 ) ).save( citationCaptor.capture() );
        List<String> pairs = new ArrayList<>();
        for( CitationEntity citation : citationCaptor.getAllValues() ){
            pairs.add( citation.getIssueId() + "-" + citation.getMessageId() );
        }
        assertEquals( List.of( "40-15" , "40-16" , "41-17" ) , pairs );
    }

    @Test
    @DisplayName ("자료 없음 , 실패는 이슈 없이 회차 한 줄만 남긴다")
    void saveNoIssue() throws Exception {
        when( runRepository.save( any( RunEntity.class ) ) ).thenReturn( RunEntity.builder().runId( 8L ).build() );

        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"자료 없음\" , \"issues\" : [ ] }" )
                .andExpect( content().string( "true" ) );
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"실패\" }" )
                .andExpect( content().string( "true" ) );

        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository , times( 2 ) ).save( runCaptor.capture() );
        assertEquals( "자료 없음" , runCaptor.getAllValues().get( 0 ).getStatus() );
        assertEquals( "실패" , runCaptor.getAllValues().get( 1 ).getStatus() );
        verify( issueRepository , never() ).save( any( IssueEntity.class ) );
    }

    @Test
    @DisplayName ("결과 모양이 틀리면 아무것도 저장하지 않고 false")
    void saveRefused() throws Exception {
        String issue99 = "{ \"ranking\" : 1 , \"title\" : \"금리\" , \"score\" : 100 , \"messageIds\" : [ 99 ] }";
        String noMessage = "{ \"ranking\" : 1 , \"title\" : \"금리\" , \"score\" : 100 , \"messageIds\" : [ ] }";
        String noTitle = "{ \"ranking\" : 1 , \"title\" : \" \" , \"score\" : 100 , \"messageIds\" : [ 15 ] }";

    //  1. 성공인데 이슈가 없음 , 자료 없음인데 이슈가 있음
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ ] }" )
                .andExpect( content().string( "false" ) );
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"자료 없음\" , \"issues\" : [ " + issue99 + " ] }" )
                .andExpect( content().string( "false" ) );

    //  2. 없는 결과 이름 , 회차 시각 없음
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"완료\" , \"issues\" : [ ] }" )
                .andExpect( content().string( "false" ) );
        postJson( "/internal/market/issues" , "{ \"status\" : \"자료 없음\" , \"issues\" : [ ] }" )
                .andExpect( content().string( "false" ) );

    //  3. DB 에 없는 글 번호 ( 99 ) , 묶은 글이 없는 이슈 , 빈 제목
        when( messageRepository.findAllById( anyIterable() ) ).thenReturn( List.of() );
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ " + issue99 + " ] }" )
                .andExpect( content().string( "false" ) );
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ " + noMessage + " ] }" )
                .andExpect( content().string( "false" ) );
        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ " + noTitle + " ] }" )
                .andExpect( content().string( "false" ) );

        verify( runRepository , never() ).save( any( RunEntity.class ) );
        verify( issueRepository , never() ).save( any( IssueEntity.class ) );
        verify( citationRepository , never() ).save( any( CitationEntity.class ) );
    }

    @Test
    @DisplayName ("저장하다 DB 오류가 나면 false ( 저장한 것은 트랜잭션이 되돌린다 )")
    void saveError() throws Exception {
        when( runRepository.save( any( RunEntity.class ) ) ).thenThrow( new RuntimeException( "DB 연결 실패" ) );

        postJson( "/internal/market/issues" , "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"실패\" , \"issues\" : [ ] }" )
                .andExpect( status().isOk() )
                .andExpect( content().string( "false" ) );
    }

    @Test
    @DisplayName ("AI 피드백 : 기다리는 예측은 PredictionService 에 , 결과 저장은 FeedbackService 에 맡기고 저장 오류는 false")
    void feedback() throws Exception {
        when( predictionService.findPending() ).thenReturn( List.of( PredictionDto.builder().predictionId( 3L ).build() ) );
        mockMvc.perform( get( "/internal/market/feedback" ).header( "X-Market-Token" , TOKEN ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$[0].predictionId" ).value( 3 ) );

        when( feedbackService.save( any() ) ).thenReturn( true );
        postJson( "/internal/market/feedback" , "{ \"scheduledFor\" : \"2026-11-30T08:40:00\" , \"status\" : \"자료 없음\" }" )
                .andExpect( content().string( "true" ) );

        when( feedbackService.save( any() ) ).thenThrow( new RuntimeException( "DB 오류" ) );
        postJson( "/internal/market/feedback" , "{ \"scheduledFor\" : \"2026-11-30T08:40:00\" , \"status\" : \"자료 없음\" }" )
                .andExpect( content().string( "false" ) );
    }

    @Test
    @DisplayName ("도구 대화 : 모델의 답 한 칸을 { content } 로 , 대화가 없으면 400 , 키가 없으면 503 , 한도 초과는 429")
    void chat() throws Exception {
        String json = "{ \"system\" : \"시황 도우미\" , \"contents\" : [ { \"role\" : \"user\" , \"parts\" : [ { \"text\" : \"오늘 이슈\" } ] } ] , \"tools\" : [ ] }";

        postJson( "/internal/market/ai/chat" , json ).andExpect( status().isServiceUnavailable() );

        when( geminiService.hasKey() ).thenReturn( true );
        postJson( "/internal/market/ai/chat" , "{ \"system\" : \"시황 도우미\" , \"contents\" : [ ] }" ).andExpect( status().isBadRequest() );

        when( geminiService.chat( any() , any() , any() ) ).thenReturn( Map.of( "role" , "model" , "parts" , List.of( Map.of( "functionCall" , Map.of( "name" , "find_issues" ) ) ) ) );
        postJson( "/internal/market/ai/chat" , json )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.content.parts[0].functionCall.name" ).value( "find_issues" ) );

        when( geminiService.chat( any() , any() , any() ) ).thenThrow( HttpClientErrorException.create( HttpStatus.TOO_MANY_REQUESTS , "한도" , null , null , null ) );
        postJson( "/internal/market/ai/chat" , json ).andExpect( status().isTooManyRequests() );
    }

    @Test
    @DisplayName ("AI 도우미 도구 자료 : 이슈 , 시장 값 , 그 사람 최근 예측 ( 토큰이 있어야 한다 )")
    void toolData() throws Exception {
        when( indicatorService.findRecent() ).thenReturn( List.of( IndicatorDto.builder().code( "KOSPI" ).build() ) );
        mockMvc.perform( get( "/internal/market/indicators" ).header( "X-Market-Token" , TOKEN ) )
                .andExpect( jsonPath( "$[0].code" ).value( "KOSPI" ) );

        when( predictionService.findRecent( 1L ) ).thenReturn( List.of( PredictionDto.builder().predictionId( 3L ).build() ) );
        mockMvc.perform( get( "/internal/market/predictions" ).param( "userId" , "1" ).header( "X-Market-Token" , TOKEN ) )
                .andExpect( jsonPath( "$[0].predictionId" ).value( 3 ) );
        mockMvc.perform( get( "/internal/market/predictions" ).param( "userId" , "1" ) ).andExpect( status().isUnauthorized() );

        mockMvc.perform( get( "/internal/market/issues" ).header( "X-Market-Token" , TOKEN ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.issues" ).isEmpty() );
    }
}
