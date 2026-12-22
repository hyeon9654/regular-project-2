package external.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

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

//  한 메소드에 붙은 예약들이 이 시각 다음에 처음 도는 시각 ( 두 예약 중 이른 것 , @Scheduled 를 두 번 붙이면 getAnnotationsByType 으로 모두 꺼낸다 )
    private ZonedDateTime next( String method , ZonedDateTime time ) throws Exception {
        ZonedDateTime first = null;
        for( Scheduled scheduled : MarketScheduler.class.getMethod( method ).getAnnotationsByType( Scheduled.class ) ){
            ZonedDateTime next = CronExpression.parse( scheduled.cron() ).next( time );
            if( first == null || next.isBefore( first ) ){ first = next; }
        }
        return first;
    }

//  하루 동안 이 메소드가 도는 시각들 ( 시 : 분 )
    private List<String> dayTimes( String method , int year , int month , int day ) throws Exception {
        List<String> times = new ArrayList<>();
        ZonedDateTime time = ZonedDateTime.of( year , month , day , 0 , 0 , 0 , 0 , TradeDayService.SEOUL );
        ZonedDateTime end = time.plusDays( 1 );
        while( true ){
            time = next( method , time );
            if( time.isBefore( end ) == false ){ break; }
            times.add( String.format( "%02d:%02d" , time.getHour() , time.getMinute() ) );
        }
        return times;
    }

    @Test
    @DisplayName ("시황 예약은 모두 한국 시각 , 시황 전용 스레드 ( marketTaskScheduler ) 에서 돈다")
    void marketThread(){
        int count = 0;
        for( Method method : MarketScheduler.class.getMethods() ){
            for( Scheduled scheduled : method.getAnnotationsByType( Scheduled.class ) ){
                assertEquals( "Asia/Seoul" , scheduled.zone() , method.getName() );
                assertEquals( "marketTaskScheduler" , scheduled.scheduler() , method.getName() );
                count++;
            }
        }
        assertEquals( 7 , count );
    }

    @Test
    @DisplayName ("텔레그램 예약은 거래일 6시부터 18시까지 10분마다 ( 하루 73번 , 주말은 쉰다 )")
    void telegramCron() throws Exception {
        List<String> times = dayTimes( "telegramRound" , 2026 , 12 , 7 );
        assertEquals( 73 , times.size() );
        assertEquals( "06:00" , times.get( 0 ) );
        assertEquals( "06:10" , times.get( 1 ) );
        assertEquals( "17:50" , times.get( 71 ) );
        assertEquals( "18:00" , times.get( 72 ) );

    //  금요일 18시 다음은 월요일 6시
        ZonedDateTime friday18 = ZonedDateTime.of( 2026 , 12 , 4 , 18 , 0 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 6 , 0 , 0 , 0 , TradeDayService.SEOUL ) , next( "telegramRound" , friday18 ) );
        assertEquals( 0 , dayTimes( "telegramRound" , 2026 , 12 , 5 ).size() );
    }

    @Test
    @DisplayName ("텔레그램 수집을 안 켰으면 DB 도 , 텔레그램도 건드리지 않는다")
    void telegramOff(){
        marketScheduler.telegramRound();

        verifyNoInteractions( tradeDayService );
        verify( telegramService , never() ).collect( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("휴장일에는 텔레그램도 수집하지 않는다")
    void telegramHoliday(){
        when( telegramService.isOn() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 25 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( false );

        marketScheduler.telegramRound();

        verify( telegramService , never() ).collect( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("텔레그램 수집은 회차 시각으로 정한 범위 ( 마지막으로 읽은 회차 10분 전부터 ) 를 읽는다")
    void telegramRuns(){
        LocalDateTime monday7 = LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 );
        LocalDateTime since640 = LocalDateTime.of( 2026 , 12 , 7 , 6 , 40 );
        when( telegramService.isOn() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( true );
        when( tradeDayService.scheduledMinute() ).thenReturn( monday7 );
        when( telegramService.since( monday7 ) ).thenReturn( since640 );

        marketScheduler.telegramRound();

        verify( telegramService ).collect( since640 );
    }

    @Test
    @DisplayName ("이슈 묶기 예약은 거래일 6시 5분부터 18시 5분까지 10분마다 ( 텔레그램 수집 5분 뒤 , 16시 5분 회차는 AI 피드백의 그날 이슈 )")
    void issueCron() throws Exception {
        List<String> times = dayTimes( "issueRound" , 2026 , 12 , 7 );
        assertEquals( 73 , times.size() );
        assertEquals( "06:05" , times.get( 0 ) );
        assertEquals( "18:05" , times.get( 72 ) );
        assertTrue( times.contains( "16:05" ) );

    //  금요일 18시 5분 다음은 월요일 6시 5분
        ZonedDateTime friday185 = ZonedDateTime.of( 2026 , 12 , 4 , 18 , 5 , 0 , 0 , TradeDayService.SEOUL );
        assertEquals( ZonedDateTime.of( 2026 , 12 , 7 , 6 , 5 , 0 , 0 , TradeDayService.SEOUL ) , next( "issueRound" , friday185 ) );
    }

    @Test
    @DisplayName ("서버3 시황 주소와 토큰이 없으면 DB 도 , 서버3 시황 도 건드리지 않는다")
    void issueNoServer3(){
        marketScheduler.issueRound();

        verifyNoInteractions( tradeDayService );
        verify( issueService , never() ).start( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("휴장일에는 이슈 묶기를 부탁하지 않는다")
    void issueHoliday(){
        when( issueService.hasJobQueue() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 25 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( false );

        marketScheduler.issueRound();

        verify( issueService , never() ).start( any( LocalDateTime.class ) );
    }

    @Test
    @DisplayName ("거래일 7시 5분에는 지금 시각을 회차 시각으로 서버3 시황 에 묶기를 부탁하고 , 오류가 나도 예약 작업은 멈추지 않는다")
    void issueRuns(){
        LocalDateTime monday75 = LocalDateTime.of( 2026 , 12 , 7 , 7 , 5 );
        when( issueService.hasJobQueue() ).thenReturn( true );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( true );
        when( tradeDayService.scheduledMinute() ).thenReturn( monday75 );

        marketScheduler.issueRound();
        verify( issueService ).start( monday75 );

        when( issueService.start( monday75 ) ).thenThrow( new RuntimeException( "DB 연결 실패" ) );
        assertDoesNotThrow( () -> marketScheduler.issueRound() );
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
        when( tradeDayService.scheduledMinute() ).thenReturn( monday840 );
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
        when( tradeDayService.scheduledMinute() ).thenReturn( monday830 );
        marketScheduler.recheck();
        verify( scoreService ).scorePending();
        verify( feedbackService , never() ).start( any() );

    //  2. 10시 : 피드백 부탁
        when( tradeDayService.scheduledMinute() ).thenReturn( monday830.withHour( 10 ).withMinute( 0 ) );
        marketScheduler.recheck();
        verify( feedbackService ).start( monday830.withHour( 10 ).withMinute( 0 ) );

    //  3. 18시 : 쉰다 , 채점이 오류를 내도 멈추지 않는다
        when( tradeDayService.scheduledMinute() ).thenReturn( monday830.withHour( 18 ).withMinute( 0 ) );
        when( scoreService.scorePending() ).thenThrow( new RuntimeException( "DB 오류" ) );
        assertDoesNotThrow( () -> marketScheduler.recheck() );
        verify( feedbackService , times( 1 ) ).start( any() );
    }
}
