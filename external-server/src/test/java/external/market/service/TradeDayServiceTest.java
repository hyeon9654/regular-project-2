package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import external.market.model.repository.HolidayRepository;

/*
    거래일 계산 시험 ( DB 대신 mock 휴장일 저장소 )
    2026-12-04 금 , 12-05 토 , 12-06 일 , 12-07 월 , 12-25 금 ( 성탄절 )
*/

class TradeDayServiceTest {

    private final HolidayRepository holidayRepository = mock( HolidayRepository.class );
    private final TradeDayService tradeDayService = new TradeDayService( holidayRepository );

    @Test
    @DisplayName ("토 , 일 , 휴장일은 거래일이 아니다")
    void isTradeDay(){
        when( holidayRepository.existsById( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( true );

        assertTrue( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 4 ) ) );       // 금
        assertFalse( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 5 ) ) );      // 토
        assertFalse( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 6 ) ) );      // 일
        assertFalse( tradeDayService.isTradeDay( LocalDate.of( 2026 , 12 , 25 ) ) );     // 성탄절
    }

    @Test
    @DisplayName ("앞 거래일 : 화 ==>> 월 , 월 ==>> 금 , 휴장일 다음 월 ==>> 휴장일 앞 목")
    void previousTradeDay(){
        when( holidayRepository.existsById( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( true );

        assertEquals( LocalDate.of( 2026 , 12 , 7 ) , tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 8 ) ) );
        assertEquals( LocalDate.of( 2026 , 12 , 4 ) , tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) );
        assertEquals( LocalDate.of( 2026 , 12 , 24 ) , tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 28 ) ) );
    }

    @Test
    @DisplayName ("다음 거래일 : 금요일 다음은 월요일 , 휴장일 ( 12.25 ) 앞날 다음은 휴장일 다음 날")
    void nextTradeDay(){
        when( holidayRepository.existsById( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( true );

        assertEquals( LocalDate.of( 2026 , 12 , 8 ) , tradeDayService.nextTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) );
        assertEquals( LocalDate.of( 2026 , 12 , 7 ) , tradeDayService.nextTradeDay( LocalDate.of( 2026 , 12 , 4 ) ) );
        assertEquals( LocalDate.of( 2026 , 12 , 28 ) , tradeDayService.nextTradeDay( LocalDate.of( 2026 , 12 , 24 ) ) );
    }

    @Test
    @DisplayName ("예약 회차 시각은 가장 가까운 분 : 1초 일찍 돌아도 06:59 가 아니라 07:00")
    void roundMinute(){
        assertEquals( LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 ) , TradeDayService.roundMinute( LocalDateTime.of( 2026 , 12 , 7 , 6 , 59 , 59 ) ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 ) , TradeDayService.roundMinute( LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 , 0 ) ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 ) , TradeDayService.roundMinute( LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 , 20 ) ) );
    //  자정 바로 전이면 다음 날 0시
        assertEquals( LocalDateTime.of( 2026 , 12 , 8 , 0 , 0 ) , TradeDayService.roundMinute( LocalDateTime.of( 2026 , 12 , 7 , 23 , 59 , 59 ) ) );
    }

}
