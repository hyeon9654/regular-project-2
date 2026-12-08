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
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;
import external.market.service.EcosService;
import external.market.service.KrxService;
import external.market.service.RunService;
import external.market.service.TelegramService;
import external.market.service.TradeDayService;

/*
    작업 회차 API 시험 ( DB , 바깥 API 대신 mock )
    MockMvc : 서버를 켜지 않고 컨트롤러 주소에 가짜 요청을 보내 , 돌아온 JSON 을 확인한다
*/

class RunControllerTest {

    private final RunRepository runRepository = mock( RunRepository.class );
    private final EcosService ecosService = mock( EcosService.class );
    private final KrxService krxService = mock( KrxService.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
            new RunController( new RunService( runRepository , ecosService , krxService , tradeDayService , telegramService ) ) ).build();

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

    @Test
    @DisplayName ("최근 회차를 DB 가 준 순서 ( 번호 큰 것부터 ) 그대로 돌려준다")
    void findRecent() throws Exception {
        when( runRepository.findTop10ByOrderByRunIdDesc() ).thenReturn( List.of(
                run( 2L , "ECOS" , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 ) , "자료 없음" , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 , 8 ) ) ,
                run( 1L , "KRX" , LocalDateTime.of( 2026 , 12 , 4 , 8 , 0 ) , "성공" , LocalDateTime.of( 2026 , 12 , 4 , 8 , 0 , 10 ) ) ) );

        mockMvc.perform( get( "/api/staff/market/runs" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].runId" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].job" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[0].scheduledFor" ).value( "2026-12-07T08:00:00" ) )
                .andExpect( jsonPath( "$[0].status" ).value( "자료 없음" ) )
                .andExpect( jsonPath( "$[0].createdAt" ).value( "2026-12-07T08:00:08" ) )
                .andExpect( jsonPath( "$[1].runId" ).value( 1 ) )
                .andExpect( jsonPath( "$[1].job" ).value( "KRX" ) );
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
        when( runRepository.findById( 2L ) ).thenReturn( run8( 2L , "이슈 묶기" , "자료 없음" ) );   // 서버4 작업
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
    }

    @Test
    @DisplayName ("다시 실행하다 저장 오류가 나면 false")
    void retryError() throws Exception {
        when( runRepository.findById( 10L ) ).thenReturn( run8( 10L , "ECOS" , "자료 없음" ) );
        when( ecosService.hasKey() ).thenReturn( true );
        when( ecosService.collect() ).thenThrow( new RuntimeException( "저장 오류" ) );

        retry( 10 ).andExpect( status().isOk() ).andExpect( content().string( "false" ) );
    }

}
