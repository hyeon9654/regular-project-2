package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;
import external.market.service.EcosService;
import external.market.service.FeedbackService;
import external.market.service.IssueService;
import external.market.service.KrxService;
import external.market.service.RunService;
import external.market.service.TelegramService;
import external.market.service.TradeDayService;
import external.market.service.AnalystService;

/*
    작업 회차 API 시험 ( DB , 바깥 API 대신 mock )
    MockMvc : 서버를 켜지 않고 컨트롤러 주소에 가짜 요청을 보내 , 돌아온 JSON 을 확인한다
*/

class RunControllerTest {

//  10분마다 도는 작업 ( T6 최근 회차에서 2줄씩만 , RunService 와 같다 )
    private static final List<String> FREQUENT = List.of( "텔레그램" , "이슈 묶기" );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final EcosService ecosService = mock( EcosService.class );
    private final KrxService krxService = mock( KrxService.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final IssueService issueService = mock( IssueService.class );
    private final FeedbackService feedbackService = mock( FeedbackService.class );
    private final AnalystService analystService = mock( AnalystService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
            new RunController( new RunService( runRepository , ecosService , krxService , tradeDayService , telegramService , issueService , feedbackService ) , analystService ) ).build();

//  DB 에 있는 회차 한 줄 ( 기록 일시는 BaseTime 이 채우는 값이라 시험에서는 직접 넣는다 )
    private RunEntity run( Long runId , String job , LocalDateTime scheduledFor , String status , LocalDateTime createdAt ){
        RunEntity run = RunEntity.builder().runId( runId ).job( job ).scheduledFor( scheduledFor ).status( status ).build();
        ReflectionTestUtils.setField( run , "createdAt" , createdAt );
        return run;
    }

//  12월 7일 8시 회차 한 줄 ( 다시 실행 시험용 )
    private Optional<RunEntity> run8( Long runId , String job , String status ){
        LocalDateTime eight = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );
        return Optional.of( run( runId , job , eight , status , eight.plusSeconds( 10 ) ) );
    }

//  다시 실행 요청 ( POST , 본문 { "runId" : 번호 } )
    private ResultActions retry( long runId ) throws Exception {
        return mockMvc.perform( post( "/api/staff/market/runs" )
                .contentType( MediaType.APPLICATION_JSON )
                .content( "{ \"runId\" : " + runId + " }" ) );
    }

//  로그인한 직원은 시황에 초대된 관리자 ( 사용자 번호 1 ) , 초대 확인은 AnalystServiceTest 에서 따로 본다
    @BeforeEach
    void setUp(){
        when( analystService.findUserId() ).thenReturn( 1L );
        when( analystService.isAdmin() ).thenReturn( true );
    }

    @Test
    @DisplayName ("최근 회차를 DB 가 준 순서 ( 번호 큰 것부터 ) 그대로 , 받으려던 거래일과 다시 확인하는지를 붙여 돌려준다")
    void findRecent() throws Exception {
        when( runRepository.findTop10ByJobNotInOrderByRunIdDesc( FREQUENT ) ).thenReturn( List.of(
                run( 2L , "ECOS" , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 ) , "자료 없음" , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 , 8 ) ) ,
                run( 1L , "KRX" , LocalDateTime.of( 2026 , 12 , 4 , 8 , 0 ) , "성공" , LocalDateTime.of( 2026 , 12 , 4 , 8 , 0 , 10 ) ) ) );
    //  지금 12월 7일 ( 월 ) 8시 5분 , 12월 7일의 앞 거래일은 4일 ( 금 ) , 4일의 앞 거래일은 3일 ( 목 )
        when( tradeDayService.nowMinute() ).thenReturn( LocalDateTime.of( 2026 , 12 , 7 , 8 , 5 ) );
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 4 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 3 ) );
        when( ecosService.hasKey() ).thenReturn( true );

        mockMvc.perform( get( "/api/staff/market/runs" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].runId" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].job" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[0].scheduledFor" ).value( "2026-12-07T08:00:00" ) )
                .andExpect( jsonPath( "$[0].status" ).value( "자료 없음" ) )
                .andExpect( jsonPath( "$[0].createdAt" ).value( "2026-12-07T08:00:08" ) )
                .andExpect( jsonPath( "$[0].tradeDate" ).value( "2026-12-04" ) )
                .andExpect( jsonPath( "$[0].recheck" ).value( true ) )
                .andExpect( jsonPath( "$[1].tradeDate" ).value( "2026-12-03" ) )
                .andExpect( jsonPath( "$[1].recheck" ).value( false ) )
                .andExpect( jsonPath( "$[1].runId" ).value( 1 ) )
                .andExpect( jsonPath( "$[1].job" ).value( "KRX" ) );
    }

    @Test
    @DisplayName ("다시 확인 표시는 그 작업의 가장 최근 자료 없음 회차가 오늘 것일 때만 , 17시 30분 전까지")
    void findRecentRecheck() throws Exception {
        LocalDateTime monday8 = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );
        when( runRepository.findTop10ByJobNotInOrderByRunIdDesc( FREQUENT ) ).thenReturn( List.of(
                run( 4L , "ECOS" , monday8.plusMinutes( 90 ) , "자료 없음" , monday8.plusMinutes( 90 ) ) ,      // ECOS 가장 최근
                run( 2L , "ECOS" , monday8 , "자료 없음" , monday8 ) ,                                         // 뒤에 ECOS 회차가 또 있음
                run( 1L , "KRX" , monday8.minusDays( 3 ) , "자료 없음" , monday8.minusDays( 3 ) ) ) );        // 오늘 회차가 아님
        when( runRepository.findTop2ByJobOrderByRunIdDesc( "텔레그램" ) ).thenReturn( List.of(
                run( 3L , "텔레그램" , monday8.minusHours( 1 ) , "자료 없음" , monday8.minusHours( 1 ) ) ) );   // 서버1 이 다시 확인하지 않는 작업
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( true );

    //  1. 10시 : ECOS 가장 최근 회차만 다시 확인 , 텔레그램은 받으려던 거래일도 없다
        when( tradeDayService.nowMinute() ).thenReturn( monday8.plusHours( 2 ) );
        mockMvc.perform( get( "/api/staff/market/runs" ) )
                .andExpect( jsonPath( "$[0].recheck" ).value( true ) )
                .andExpect( jsonPath( "$[1].recheck" ).value( false ) )
                .andExpect( jsonPath( "$[1].tradeDate" ).isEmpty() )
                .andExpect( jsonPath( "$[2].recheck" ).value( false ) )
                .andExpect( jsonPath( "$[3].recheck" ).value( false ) );

    //  2. 17시 30분 : 마지막 확인이 지금 돌았으니 더는 다시 확인하지 않는다
        when( tradeDayService.nowMinute() ).thenReturn( LocalDateTime.of( 2026 , 12 , 7 , 17 , 30 ) );
        mockMvc.perform( get( "/api/staff/market/runs" ) )
                .andExpect( jsonPath( "$[0].recheck" ).value( false ) );
    }

    @Test
    @DisplayName ("?date= 를 붙이면 예정 시각이 그날인 회차를 모두 최근 것부터 돌려준다 ( T1 오늘 작업 )")
    void findDay() throws Exception {
        LocalDateTime monday0 = LocalDateTime.of( 2026 , 12 , 7 , 0 , 0 );
    //  12월 7일 0시부터 8일 0시 전까지 , 7시 텔레그램 · 7시 5분 이슈 묶기 · 8시 ECOS
        when( runRepository.findByScheduledForGreaterThanEqualAndScheduledForLessThanOrderByRunIdDesc( monday0 , monday0.plusDays( 1 ) ) ).thenReturn( List.of(
                run( 3L , "ECOS" , monday0.plusHours( 8 ) , "성공" , monday0.plusHours( 8 ).plusSeconds( 13 ) ) ,
                run( 2L , "이슈 묶기" , monday0.plusHours( 7 ).plusMinutes( 5 ) , "성공" , monday0.plusHours( 7 ).plusMinutes( 6 ) ) ,
                run( 1L , "텔레그램" , monday0.plusHours( 7 ) , "자료 없음" , monday0.plusHours( 7 ).plusMinutes( 1 ) ) ) );
        when( tradeDayService.nowMinute() ).thenReturn( monday0.plusHours( 9 ) );
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );

        mockMvc.perform( get( "/api/staff/market/runs" ).param( "date" , "2026-12-07" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 3 ) )
                .andExpect( jsonPath( "$[0].job" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[0].tradeDate" ).value( "2026-12-04" ) )
                .andExpect( jsonPath( "$[0].recheck" ).value( false ) )
                .andExpect( jsonPath( "$[1].job" ).value( "이슈 묶기" ) )
                .andExpect( jsonPath( "$[1].tradeDate" ).isEmpty() )
                .andExpect( jsonPath( "$[2].job" ).value( "텔레그램" ) )
                .andExpect( jsonPath( "$[2].scheduledFor" ).value( "2026-12-07T07:00:00" ) )
                .andExpect( jsonPath( "$[2].status" ).value( "자료 없음" ) );
        verify( runRepository , never() ).findTop10ByJobNotInOrderByRunIdDesc( anyList() );
    }

    @Test
    @DisplayName ("?date= 모양이 틀리면 ( 12.07 ) 400 으로 돌려보내고 DB 를 보지 않는다")
    void findDayWrongDate() throws Exception {
        mockMvc.perform( get( "/api/staff/market/runs" ).param( "date" , "12.07" ) )
                .andExpect( status().isBadRequest() );
        verify( runRepository , never() ).findByScheduledForGreaterThanEqualAndScheduledForLessThanOrderByRunIdDesc( any( LocalDateTime.class ) , any( LocalDateTime.class ) );
        verify( runRepository , never() ).findTop10ByJobNotInOrderByRunIdDesc( anyList() );
    }

    @Test
    @DisplayName ("10분마다 도는 텔레그램 , 이슈 묶기는 최근 2줄씩만 , ECOS 같은 나머지 작업이 밀려나지 않는다 ( 번호 큰 것부터 10줄 )")
    void findRecentFrequent() throws Exception {
        LocalDateTime monday8 = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );
        when( runRepository.findTop10ByJobNotInOrderByRunIdDesc( FREQUENT ) ).thenReturn( List.of(
                run( 10L , "ECOS" , monday8 , "성공" , monday8 ) , run( 9L , "KRX" , monday8 , "성공" , monday8 ) ) );
        when( runRepository.findTop2ByJobOrderByRunIdDesc( "텔레그램" ) ).thenReturn( List.of(
                run( 40L , "텔레그램" , monday8.plusHours( 2 ) , "성공" , monday8.plusHours( 2 ) ) , run( 38L , "텔레그램" , monday8.plusMinutes( 110 ) , "자료 없음" , monday8.plusMinutes( 110 ) ) ) );
        when( runRepository.findTop2ByJobOrderByRunIdDesc( "이슈 묶기" ) ).thenReturn( List.of(
                run( 39L , "이슈 묶기" , monday8.plusMinutes( 115 ) , "성공" , monday8.plusMinutes( 116 ) ) , run( 37L , "이슈 묶기" , monday8.plusMinutes( 105 ) , "성공" , monday8.plusMinutes( 106 ) ) ) );
        when( tradeDayService.nowMinute() ).thenReturn( monday8.plusHours( 2 ) );

        mockMvc.perform( get( "/api/staff/market/runs" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 6 ) )
                .andExpect( jsonPath( "$[0].runId" ).value( 40 ) )
                .andExpect( jsonPath( "$[1].runId" ).value( 39 ) )
                .andExpect( jsonPath( "$[3].runId" ).value( 37 ) )
                .andExpect( jsonPath( "$[4].job" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[5].job" ).value( "KRX" ) );
    }

    @Test
    @DisplayName ("ECOS 자료 없음 회차를 다시 실행하면 ECOS 를 다시 받는다")
    void retryEcos() throws Exception {
        when( runRepository.findById( 10L ) ).thenReturn( run8( 10L , "ECOS" , "자료 없음" ) );
        when( ecosService.hasKey() ).thenReturn( true );

        retry( 10 ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );
        verify( ecosService ).collect();
    }

    @Test
    @DisplayName ("KRX 는 그 회차가 받으려던 날 ( 회차 날짜의 앞 거래일 ) 을 다시 받는다")
    void retryKrx() throws Exception {
        when( runRepository.findById( 5L ) ).thenReturn( run8( 5L , "KRX" , "자료 없음" ) );
        when( krxService.hasKey() ).thenReturn( true );
    //  12월 7일 ( 월 ) 의 앞 거래일은 12월 4일 ( 금 )
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );

        retry( 5 ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );
        verify( krxService ).collect( LocalDate.of( 2026 , 12 , 4 ) );
    }

    @Test
    @DisplayName ("텔레그램은 그 회차와 같은 범위를 다시 읽는다 ( 지금 수집 중이면 false )")
    void retryTelegram() throws Exception {
        LocalDateTime friday7 = LocalDateTime.of( 2026 , 12 , 4 , 7 , 0 );
        when( runRepository.findById( 20L ) ).thenReturn( run8( 20L , "텔레그램" , "자료 없음" ) );
        when( telegramService.isOn() ).thenReturn( true );
        when( telegramService.since( LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 ) ) ).thenReturn( friday7 );

    //  1. 다시 읽었으면 결과에 status 가 있다 ==>> true
        when( telegramService.collect( friday7 ) ).thenReturn( Map.of( "job" , "텔레그램" , "status" , "성공" ) );
        retry( 20 ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

    //  2. 지금 수집 중이면 새로 시작하지 않아 status 가 없다 ==>> false
        when( telegramService.collect( friday7 ) ).thenReturn( Map.of( "message" , "지금 수집 중이라 새로 시작하지 않았습니다." ) );
        retry( 20 ).andExpect( status().isOk() ).andExpect( content().string( "false" ) );
    }

    @Test
    @DisplayName ("자료 없음이 아니거나 , 서버1 에 없는 작업이거나 , 키가 없거나 , 수집을 안 켰거나 , 없는 회차면 다시 실행하지 않는다")
    void retryRefused() throws Exception {
        when( ecosService.hasKey() ).thenReturn( false );
        when( krxService.hasKey() ).thenReturn( true );
        when( runRepository.findById( 1L ) ).thenReturn( run8( 1L , "KRX" , "성공" ) );
        when( runRepository.findById( 2L ) ).thenReturn( run8( 2L , "이슈 묶기" , "자료 없음" ) );   // 서버3 시황 연결 설정 없음
        when( runRepository.findById( 3L ) ).thenReturn( run8( 3L , "ECOS" , "자료 없음" ) );        // ECOS 키 없음
        when( runRepository.findById( 4L ) ).thenReturn( run8( 4L , "텔레그램" , "자료 없음" ) );    // 텔레그램 수집 안 켬
        when( runRepository.findById( 99L ) ).thenReturn( Optional.empty() );

        retry( 1 ).andExpect( content().string( "false" ) );
        retry( 2 ).andExpect( content().string( "false" ) );
        retry( 3 ).andExpect( content().string( "false" ) );
        retry( 4 ).andExpect( content().string( "false" ) );
        retry( 99 ).andExpect( content().string( "false" ) );

        verify( ecosService , never() ).collect();
        verify( krxService , never() ).collect( any( LocalDate.class ) );
        verify( telegramService , never() ).collect( any( LocalDateTime.class ) );
        verify( issueService , never() ).start( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("이슈 묶기는 그 회차와 같은 시각으로 서버3 시황 에 다시 부탁한다 ( 이미 묶는 중이면 false )")
    void retryIssue() throws Exception {
        LocalDateTime seven5 = LocalDateTime.of( 2026 , 12 , 7 , 7 , 5 );
        RunEntity issueRun = run( 30L , "이슈 묶기" , seven5 , "자료 없음" , seven5.plusSeconds( 3 ) );
        when( runRepository.findById( 30L ) ).thenReturn( Optional.of( issueRun ) );
        when( issueService.hasJobQueue() ).thenReturn( true );

    //  1. 서버3 시황 이 시작했다고 답함 ==>> true
        when( issueService.start( seven5 ) ).thenReturn( true );
        retry( 30 ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

    //  2. 서버3 시황 이 이미 묶는 중이라고 답함 ==>> false
        when( issueService.start( seven5 ) ).thenReturn( false );
        retry( 30 ).andExpect( status().isOk() ).andExpect( content().string( "false" ) );

        verify( issueService , times( 2 ) ).start( seven5 );
    }

    @Test
    @DisplayName ("다시 실행하다 저장 오류가 나면 false")
    void retryError() throws Exception {
        when( runRepository.findById( 10L ) ).thenReturn( run8( 10L , "ECOS" , "자료 없음" ) );
        when( ecosService.hasKey() ).thenReturn( true );
        when( ecosService.collect() ).thenThrow( new RuntimeException( "저장 오류" ) );

        retry( 10 ).andExpect( status().isOk() ).andExpect( content().string( "false" ) );
    }

    @Test
    @DisplayName ("시황에 초대되지 않은 직원은 회차 보기 · 다시 실행 모두 403 ( DB 와 바깥 API 를 보지 않는다 )")
    void notInvited() throws Exception {
        when( analystService.findUserId() ).thenReturn( null );
        when( analystService.isAdmin() ).thenReturn( false );
        mockMvc.perform( get( "/api/staff/market/runs" ) ).andExpect( status().isForbidden() );
        mockMvc.perform( get( "/api/staff/market/runs" ).param( "date" , "2026-12-07" ) ).andExpect( status().isForbidden() );
        retry( 7L ).andExpect( status().isForbidden() );
        verifyNoInteractions( runRepository , ecosService , krxService , tradeDayService , telegramService , issueService , feedbackService );
    }

    @Test
    @DisplayName ("관리자가 아닌 시황 사용자는 회차를 볼 수만 있고 다시 실행은 403")
    void notAdmin() throws Exception {
        when( analystService.isAdmin() ).thenReturn( false );
        when( runRepository.findById( 7L ) ).thenReturn( run8( 7L , "ECOS" , "자료 없음" ) );
        mockMvc.perform( get( "/api/staff/market/runs" ) ).andExpect( status().isOk() );
        retry( 7L ).andExpect( status().isForbidden() );
        verify( runRepository , never() ).findById( any() );
        verifyNoInteractions( ecosService , krxService , telegramService , issueService , feedbackService );
    }

}
