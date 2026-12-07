package external.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import external.market.service.EcosService;
import external.market.service.KrxService;
import external.market.service.TradeDayService;

/*
    시황 예약 작업 시험 ( 서비스는 모두 mock )
*/

class MarketSchedulerTest {

    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final EcosService ecosService = mock( EcosService.class );
    private final KrxService krxService = mock( KrxService.class );
    private final MarketScheduler marketScheduler = new MarketScheduler( tradeDayService , ecosService , krxService );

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

}
