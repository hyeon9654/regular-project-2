package external.market.service;

import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;

/*
    30분마다 다시 확인 시험 ( DB , 바깥 API 대신 mock )
    조회 , 다시 실행은 RunControllerTest 에서 본다
*/

class RunServiceTest {

//  2026-12-07 ( 월 ) 8시
    private static final LocalDateTime EIGHT = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final EcosService ecosService = mock( EcosService.class );
    private final KrxService krxService = mock( KrxService.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final IssueService issueService = mock( IssueService.class );
    private final FeedbackService feedbackService = mock( FeedbackService.class );
    private final RunService runService = new RunService( runRepository , ecosService , krxService , tradeDayService , telegramService , issueService , feedbackService );

    @BeforeEach
    void setUp(){
    //  12월 7일 ( 월 ) 의 앞 거래일은 12월 4일 ( 금 )
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );
    }

//  이 작업의 가장 최근 회차를 정해 두기
    private void latest( String job , LocalDateTime scheduledFor , String status ){
        RunEntity run = RunEntity.builder().runId( 1L ).job( job ).scheduledFor( scheduledFor ).status( status ).build();
        when( runRepository.findTopByJobOrderByRunIdDesc( job ) ).thenReturn( Optional.of( run ) );
    }

    @Test
    @DisplayName ("ECOS , KRX 의 오늘 8시 회차가 자료 없음이면 8시 30분에 다시 받는다 ( KRX 는 앞 거래일 )")
    void recheck(){
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( true );
        when( tradeDayService.nowMinute() ).thenReturn( EIGHT.plusMinutes( 30 ) );
        latest( "ECOS" , EIGHT , "자료 없음" );
        latest( "KRX" , EIGHT , "자료 없음" );

        runService.recheck();

        verify( ecosService ).recheck();
        verify( krxService ).recheck( LocalDate.of( 2026 , 12 , 4 ) );
    }

    @Test
    @DisplayName ("성공 회차 , 어제 회차 , 이번 확인과 같은 시각에 생긴 회차는 다시 받지 않는다")
    void notRecheck(){
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( true );

    //  1. 8시 30분 : ECOS 는 성공 회차 , KRX 는 어제 회차
        when( tradeDayService.nowMinute() ).thenReturn( EIGHT.plusMinutes( 30 ) );
        latest( "ECOS" , EIGHT , "성공" );
        latest( "KRX" , EIGHT.minusDays( 1 ) , "자료 없음" );
        runService.recheck();

    //  2. 8시 : 8시 수집이 방금 남긴 회차는 다음 확인 ( 8시 30분 ) 에서 본다
        when( tradeDayService.nowMinute() ).thenReturn( EIGHT );
        latest( "ECOS" , EIGHT , "자료 없음" );
        latest( "KRX" , EIGHT , "자료 없음" );
        runService.recheck();

        verify( ecosService , never() ).recheck();
        verify( krxService , never() ).recheck( any( LocalDate.class ) );
    }

    @Test
    @DisplayName ("17시 30분까지만 다시 받고 , 인증키가 없는 작업은 DB 도 보지 않는다")
    void recheckEnd(){
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( false );
        latest( "ECOS" , EIGHT , "자료 없음" );

    //  1. 17시 30분 : 마지막 확인
        when( tradeDayService.nowMinute() ).thenReturn( LocalDateTime.of( 2026 , 12 , 7 , 17 , 30 ) );
        runService.recheck();
        verify( ecosService , times( 1 ) ).recheck();

    //  2. 18시 : 쉰다
        when( tradeDayService.nowMinute() ).thenReturn( LocalDateTime.of( 2026 , 12 , 7 , 18 , 0 ) );
        runService.recheck();
        verify( ecosService , times( 1 ) ).recheck();

    //  KRX 는 키가 없어서 회차도 찾지 않는다
        verify( runRepository , never() ).findTopByJobOrderByRunIdDesc( "KRX" );
        verify( krxService , never() ).recheck( any( LocalDate.class ) );
    }

    @Test
    @DisplayName ("ECOS 를 다시 받다 오류가 나도 KRX 는 다시 받는다")
    void recheckError(){
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( true );
        when( tradeDayService.nowMinute() ).thenReturn( EIGHT.plusMinutes( 30 ) );
        latest( "ECOS" , EIGHT , "자료 없음" );
        latest( "KRX" , EIGHT , "자료 없음" );
        when( ecosService.recheck() ).thenThrow( new RuntimeException( "저장 오류" ) );

        runService.recheck();

        verify( krxService ).recheck( LocalDate.of( 2026 , 12 , 4 ) );
    }

}
