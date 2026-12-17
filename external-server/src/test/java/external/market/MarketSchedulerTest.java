package external.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import external.market.service.EcosService;
import external.market.service.FeedbackService;
import external.market.service.IssueService;
import external.market.service.KrxService;
import external.market.service.PredictionService;
import external.market.service.RunService;
import external.market.service.ScoreService;
import external.market.service.TelegramService;
import external.market.service.TradeDayService;

/*
    시황 예약 작업 시험 ( 서비스는 모두 mock )
    doThrow( 오류 ).when( mock ).메소드() : 돌려주는 값이 없는 ( void ) 메소드가 오류를 일으키게 할 때 쓴다
*/

class MarketSchedulerTest {

    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final EcosService ecosService = mock( EcosService.class );
    private final KrxService krxService = mock( KrxService.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final RunService runService = mock( RunService.class );
    private final IssueService issueService = mock( IssueService.class );
    private final ScoreService scoreService = mock( ScoreService.class );
    private final PredictionService predictionService = mock( PredictionService.class );
    private final FeedbackService feedbackService = mock( FeedbackService.class );
    private final MarketScheduler marketScheduler = new MarketScheduler( tradeDayService , ecosService , krxService , telegramService , runService , issueService ,
            scoreService , predictionService , feedbackService );

    @Test
    @DisplayName ("예약 시각은 월~금 아침 8시 ( 한국 ) : 금요일 9시 다음은 월요일 8시")
    void cron() throws Exception {
        Scheduled scheduled = MarketScheduler.class.getMethod( "morning" ).getAnnotation( Scheduled.class );
        assertEquals( "Asia/Seoul" , scheduled.zone() );

        CronExpression cron = CronExpression.parse( scheduled.cron() );
        ZonedDateTime friday = ZonedDateTime.of( 2026 , 12 , 4 , 9 , 0 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 8 , 0 , 0 , 0 , TradeDayService.SEOUL ) , cron.next( friday ) );
    }

    @Test
    @DisplayName ("인증키가 없으면 DB 도 , 바깥 API 도 건드리지 않는다")
    void noKey(){
        marketScheduler.morning();

        verifyNoInteractions( tradeDayService );
        verify( ecosService , never() ).collect();
        verify( krxService , never() ).collect();
    }

    @Test
    @DisplayName ("휴장일에는 수집하지 않는다")
    void holiday(){
        when( ecosService.hasKey() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 25 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( false );

        marketScheduler.morning();

        verify( ecosService , never() ).collect();
        verify( krxService , never() ).collect();
    }

    @Test
    @DisplayName ("ECOS 저장이 실패해도 KRX 는 수집한다")
    void ecosFailKrxRuns(){
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( true );
        when( ecosService.collect() ).thenThrow( new IllegalStateException( "DB 연결 실패" ) );

        marketScheduler.morning();

        verify( krxService ).collect();
    }

    @Test
    @DisplayName ("텔레그램 예약 시각은 월~금 아침 7시 , 16시 ( 한국 )")
    void telegramCron() throws Exception {
        Scheduled morning = MarketScheduler.class.getMethod( "telegramMorning" ).getAnnotation( Scheduled.class );
        Scheduled afternoon = MarketScheduler.class.getMethod( "telegramAfternoon" ).getAnnotation( Scheduled.class );
        assertEquals( "Asia/Seoul" , morning.zone() );
        assertEquals( "Asia/Seoul" , afternoon.zone() );

    //  금요일 12시 다음 아침 수집은 월요일 7시 , 월요일 7시 다음 오후 수집은 그날 16시
        ZonedDateTime friday = ZonedDateTime.of( 2026 , 12 , 4 , 12 , 0 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 7 , 0 , 0 , 0 , TradeDayService.SEOUL ) , CronExpression.parse( morning.cron() ).next( friday ) );
        ZonedDateTime monday = ZonedDateTime.of( 2026 , 12 , 7 , 7 , 0 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 16 , 0 , 0 , 0 , TradeDayService.SEOUL ) , CronExpression.parse( afternoon.cron() ).next( monday ) );
    }

    @Test
    @DisplayName ("텔레그램 수집을 안 켰으면 DB 도 , 텔레그램도 건드리지 않는다")
    void telegramOff(){
        marketScheduler.telegramMorning();
        marketScheduler.telegramAfternoon();

        verifyNoInteractions( tradeDayService );
        verify( telegramService , never() ).collect( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("휴장일에는 텔레그램도 수집하지 않는다")
    void telegramHoliday(){
        when( telegramService.isOn() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 25 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( false );

        marketScheduler.telegramMorning();

        verify( telegramService , never() ).collect( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("텔레그램 아침 수집은 지금 시각으로 정한 범위 ( 앞 거래일 7시부터 ) 를 읽는다")
    void telegramRuns(){
        LocalDateTime monday7 = LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 );
        LocalDateTime friday7 = LocalDateTime.of( 2026 , 12 , 4 , 7 , 0 );
        when( telegramService.isOn() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( true );
        when( tradeDayService.nowMinute() ).thenReturn( monday7 );
        when( telegramService.since( monday7 ) ).thenReturn( friday7 );

        marketScheduler.telegramMorning();

        verify( telegramService ).collect( friday7 );
    }

    @Test
    @DisplayName ("이슈 묶기 예약 시각은 월~금 7시 5분 , 16시 5분 ( 한국 , 텔레그램 수집 5분 뒤 )")
    void issueCron() throws Exception {
        Scheduled morning = MarketScheduler.class.getMethod( "issueMorning" ).getAnnotation( Scheduled.class );
        Scheduled afternoon = MarketScheduler.class.getMethod( "issueAfternoon" ).getAnnotation( Scheduled.class );
        assertEquals( "Asia/Seoul" , morning.zone() );
        assertEquals( "Asia/Seoul" , afternoon.zone() );

    //  금요일 8시 다음 아침 회차는 월요일 7시 5분 , 그 다음 오후 회차는 그날 16시 5분
        ZonedDateTime friday = ZonedDateTime.of( 2026 , 12 , 4 , 8 , 0 , 0 , 0 , TradeDayService.SEOUL );
        ZonedDateTime monday75 = ZonedDateTime.of( 2026 , 12 , 7 , 7 , 5 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( monday75 , CronExpression.parse( morning.cron() ).next( friday ) );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 16 , 5 , 0 , 0 , TradeDayService.SEOUL ) , CronExpression.parse( afternoon.cron() ).next( monday75 ) );
    }

    @Test
    @DisplayName ("서버3 시황 주소와 토큰이 없으면 DB 도 , 서버3 시황 도 건드리지 않는다")
    void issueNoServer3(){
        marketScheduler.issueMorning();
        marketScheduler.issueAfternoon();

        verifyNoInteractions( tradeDayService );
        verify( issueService , never() ).start( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("휴장일에는 이슈 묶기를 부탁하지 않는다")
    void issueHoliday(){
        when( issueService.hasJobQueue() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 25 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( false );

        marketScheduler.issueMorning();

        verify( issueService , never() ).start( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("거래일 7시 5분에는 지금 시각을 회차 시각으로 서버3 시황 에 묶기를 부탁하고 , 오류가 나도 예약 작업은 멈추지 않는다")
    void issueRuns(){
        LocalDateTime monday75 = LocalDateTime.of( 2026 , 12 , 7 , 7 , 5 );
        when( issueService.hasJobQueue() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( true );
        when( tradeDayService.nowMinute() ).thenReturn( monday75 );

        marketScheduler.issueMorning();
        verify( issueService ).start( monday75 );

        when( issueService.start( monday75 ) ).thenThrow( new RuntimeException( "DB 연결 실패" ) );
        assertDoesNotThrow( () -> marketScheduler.issueMorning() );
    }

    @Test
    @DisplayName ("다시 확인은 월~금 8시 ~ 17시 30분 , 30분마다 ( 한국 ) : 밤과 주말에는 쉬고 다음 평일 8시에 돈다")
    void recheckCron() throws Exception {
        Scheduled scheduled = MarketScheduler.class.getMethod( "recheck" ).getAnnotation( Scheduled.class );
        assertEquals( "Asia/Seoul" , scheduled.zone() );

        CronExpression cron = CronExpression.parse( scheduled.cron() );
        ZonedDateTime monday8 = ZonedDateTime.of( 2026 , 12 , 7 , 8 , 0 , 0 , 0 , TradeDayService.SEOUL );
        ZonedDateTime monday17 = ZonedDateTime.of( 2026 , 12 , 7 , 17 , 0 , 0 , 0 , TradeDayService.SEOUL );
        ZonedDateTime monday1730 = ZonedDateTime.of( 2026 , 12 , 7 , 17 , 30 , 0 , 0 , TradeDayService.SEOUL );
        ZonedDateTime tuesday8 = ZonedDateTime.of( 2026 , 12 , 8 , 8 , 0 , 0 , 0 , TradeDayService.SEOUL );

    //  1. 낮에는 30분마다 , 17시 30분이 마지막
        assertEquals( monday8.plusMinutes( 30 ) , cron.next( monday8 ) );
        assertEquals( monday1730 , cron.next( monday17 ) );

    //  2. 17시 30분 다음은 다음 날 8시 ( 밤에는 쉰다 )
        assertEquals( tuesday8 , cron.next( monday1730 ) );

    //  3. 금요일 17시 30분 다음 , 토요일 낮 다음은 모두 월요일 8시 ( 주말에는 쉰다 )
        ZonedDateTime friday1730 = ZonedDateTime.of( 2026 , 12 , 4 , 17 , 30 , 0 , 0 , TradeDayService.SEOUL );
        ZonedDateTime saturday = ZonedDateTime.of( 2026 , 12 , 5 , 10 , 0 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( monday8 , cron.next( friday1730 ) );
        assertEquals( monday8 , cron.next( saturday ) );
    }

    @Test
    @DisplayName ("다시 확인은 RunService 에 맡기고 , 오류가 나도 예약 작업은 멈추지 않는다")
    void recheck(){
        marketScheduler.recheck();
        verify( runService ).recheck();

        doThrow( new RuntimeException( "DB 연결 실패" ) ).when( runService ).recheck();
        assertDoesNotThrow( () -> marketScheduler.recheck() );
    }

    @Test
    @DisplayName ("AI 피드백 예약은 월~금 8시 40분 ( 한국 )")
    void feedbackCron() throws Exception {
        Scheduled scheduled = MarketScheduler.class.getMethod( "feedbackMorning" ).getAnnotation( Scheduled.class );
        assertEquals( "Asia/Seoul" , scheduled.zone() );
        CronExpression cron = CronExpression.parse( scheduled.cron() );
        ZonedDateTime friday = ZonedDateTime.of( 2026 , 12 , 4 , 9 , 0 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 8 , 40 , 0 , 0 , TradeDayService.SEOUL ) , cron.next( friday ) );
    }

    @Test
    @DisplayName ("8시 40분 : 피드백을 기다리는 예측이 있을 때만 서버3 에 부탁 , 시황 Redis 설정이 없으면 DB 도 보지 않는다")
    void feedbackMorning(){
    //  1. 시황 Redis 설정 없음
        marketScheduler.feedbackMorning();
        verifyNoInteractions( predictionService , feedbackService );

    //  2. 설정 있음 , 거래일 , 기다리는 예측 없음 ==>> 부탁 안 함
        LocalDateTime monday840 = LocalDateTime.of( 2026 , 12 , 7 , 8 , 40 );
        when( issueService.hasJobQueue() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( monday840.toLocalDate() );
        when( tradeDayService.isTradeDay( monday840.toLocalDate() ) ).thenReturn( true );
        when( tradeDayService.nowMinute() ).thenReturn( monday840 );
        marketScheduler.feedbackMorning();
        verify( feedbackService , never() ).start( any() );

    //  3. 기다리는 예측 있음 ==>> 지금 시각으로 부탁
        when( predictionService.hasPending() ).thenReturn( true );
        marketScheduler.feedbackMorning();
        verify( feedbackService ).start( monday840 );
    }

    @Test
    @DisplayName ("30분마다 : ECOS 키가 있으면 채점 , AI 피드백은 9시부터 17시 30분까지만 다시 부탁")
    void recheckScoreAndFeedback(){
        LocalDateTime monday830 = LocalDateTime.of( 2026 , 12 , 7 , 8 , 30 );
        when( ecosService.hasKey() ).thenReturn( true );
        when( issueService.hasJobQueue() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( monday830.toLocalDate() );
        when( tradeDayService.isTradeDay( monday830.toLocalDate() ) ).thenReturn( true );
        when( predictionService.hasPending() ).thenReturn( true );

    //  1. 8시 30분 : 채점만
        when( tradeDayService.nowMinute() ).thenReturn( monday830 );
        marketScheduler.recheck();
        verify( scoreService ).scorePending();
        verify( feedbackService , never() ).start( any() );

    //  2. 10시 : 피드백 부탁
        when( tradeDayService.nowMinute() ).thenReturn( monday830.withHour( 10 ).withMinute( 0 ) );
        marketScheduler.recheck();
        verify( feedbackService ).start( monday830.withHour( 10 ).withMinute( 0 ) );

    //  3. 18시 : 쉰다 , 채점이 오류를 내도 멈추지 않는다
        when( tradeDayService.nowMinute() ).thenReturn( monday830.withHour( 18 ).withMinute( 0 ) );
        when( scoreService.scorePending() ).thenThrow( new RuntimeException( "DB 오류" ) );
        assertDoesNotThrow( () -> marketScheduler.recheck() );
        verify( feedbackService , times( 1 ) ).start( any() );
    }
}
