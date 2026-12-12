package external.market.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;

import external.market.model.repository.HolidayRepository;

import lombok.RequiredArgsConstructor;

/*
    거래일 계산

    [1] 장은 토 , 일 , 휴장일 ( market.holiday 표 ) 에 쉰다
    [2] 서버 컴퓨터가 어느 나라 시각을 쓰든 한국 시각으로 계산한다 ( AWS 서버는 세계 표준시일 수 있다 )
*/

@Service
@RequiredArgsConstructor
public class TradeDayService {

//  한국 시각
    public static final ZoneId SEOUL = ZoneId.of( "Asia/Seoul" );

    private final HolidayRepository holidayRepository;


//  [1] 오늘 날짜 ( 한국 )
    public LocalDate today(){
        return LocalDate.now( SEOUL );
    }


//  [2] 지금 시각 ( 한국 , 초는 버림 ) : run 의 예정 시각에 쓴다 ( 파이썬 "%Y-%m-%d %H:%M:00" 과 같음 )
    public LocalDateTime nowMinute(){
        return LocalDateTime.now( SEOUL ).truncatedTo( ChronoUnit.MINUTES );
    }


//  [3] 장이 열리는 날인지
    public boolean isTradeDay( LocalDate day ){

    //  1. 토요일 , 일요일
        if( day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY ){ return false; }

    //  2. 휴장일 표에 있는 날
        if( holidayRepository.existsById( day ) ){ return false; }

        return true;
    }


//  [4] 이 날 바로 앞의 거래일 ( 월요일이면 금요일 , 휴장일 다음 날이면 휴장일 앞 거래일 )
    public LocalDate previousTradeDay( LocalDate day ){

        LocalDate before = day.minusDays( 1 );

    //  거래일이 나올 때까지 하루씩 뒤로
        while( isTradeDay( before ) == false ){
            before = before.minusDays( 1 );
        }
        return before;
    }


//  [5] 이 날 바로 다음 거래일 ( 금요일이면 월요일 , 휴장일 앞날이면 휴장일 다음 거래일 )
//      예측 대상일 : 오늘 9시가 지났거나 오늘이 휴장일이면 다음 거래일
    public LocalDate nextTradeDay( LocalDate day ){

        LocalDate after = day.plusDays( 1 );

    //  거래일이 나올 때까지 하루씩 앞으로
        while( isTradeDay( after ) == false ){
            after = after.plusDays( 1 );
        }
        return after;
    }

}
