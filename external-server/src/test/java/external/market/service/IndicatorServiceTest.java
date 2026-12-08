package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import external.market.model.dto.IndicatorDto;
import external.market.model.entity.IndicatorEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.RunRepository;

/*
    시장 값 저장 시험 ( DB 대신 mock 저장소 )
    ArgumentCaptor : mock 에 넘어간 값을 붙잡아서 확인한다
*/

class IndicatorServiceTest {

    private static final LocalDateTime TIME = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final IndicatorRepository indicatorRepository = mock( IndicatorRepository.class );
    private final IndicatorService indicatorService = new IndicatorService( runRepository , indicatorRepository );

    @BeforeEach
    void setUp(){
    //  run 을 저장하면 DB 처럼 회차 번호 7 을 붙여 준다
        when( runRepository.save( any( RunEntity.class ) ) ).thenAnswer( invocation -> {
            RunEntity run = invocation.getArgument( 0 );
            ReflectionTestUtils.setField( run , "runId" , 7L );
            return run;
        } );
    }

//  12월 day 일 KOSPI 값 하나
    private IndicatorDto kospi( int day , String value ){
        return IndicatorDto.builder()
                .code( "KOSPI" )
                .tradeDate( LocalDate.of( 2026 , 12 , day ) )
                .value( new BigDecimal( value ) )
                .source( "ECOS" )
                .build();
    }

    @Test
    @DisplayName ("이미 있는 값은 빼고 , 새 값만 회차 번호와 함께 저장한다")
    void saveNewOnly(){
        when( indicatorRepository.existsByCodeAndTradeDate( "KOSPI" , LocalDate.of( 2026 , 12 , 3 ) ) ).thenReturn( true );

        Map<String,Object> result = indicatorService.save( "ECOS" , TIME , false , true , false , List.of( kospi( 3 , "2610.5" ) , kospi( 4 , "2617.85" ) ) );

        assertEquals( "성공" , result.get( "status" ) );
        assertEquals( 2 , result.get( "received" ) );
        assertEquals( 1 , result.get( "saved" ) );

    //  회차 한 줄
        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( runCaptor.capture() );
        assertEquals( "ECOS" , runCaptor.getValue().getJob() );
        assertEquals( TIME , runCaptor.getValue().getScheduledFor() );
        assertEquals( "성공" , runCaptor.getValue().getStatus() );

    //  새 값 한 줄 ( 12월 4일 , 회차 번호 7 )
        ArgumentCaptor<IndicatorEntity> captor = ArgumentCaptor.forClass( IndicatorEntity.class );
        verify( indicatorRepository , times( 1 ) ).save( captor.capture() );
        assertEquals( 7L , captor.getValue().getRunId() );
        assertEquals( LocalDate.of( 2026 , 12 , 4 ) , captor.getValue().getTradeDate() );
        assertEquals( new BigDecimal( "2617.85" ) , captor.getValue().getValue() );
    }

    @Test
    @DisplayName ("받다가 오류가 났으면 실패 , 받은 것까지는 저장한다")
    void failedKeepsRows(){
        Map<String,Object> result = indicatorService.save( "ECOS" , TIME , true , false , false , List.of( kospi( 4 , "2617.85" ) ) );

        assertEquals( "실패" , result.get( "status" ) );
        assertEquals( 1 , result.get( "saved" ) );
        verify( indicatorRepository , times( 1 ) ).save( any( IndicatorEntity.class ) );
    }

    @Test
    @DisplayName ("받으려던 날 값이 없으면 자료 없음 , 회차 한 줄만 남긴다")
    void nothingNew(){
        Map<String,Object> result = indicatorService.save( "KRX" , TIME , false , false , false , List.of() );

        assertEquals( "자료 없음" , result.get( "status" ) );
        assertEquals( 0 , result.get( "saved" ) );
        verify( runRepository ).save( any( RunEntity.class ) );
        verify( indicatorRepository , never() ).save( any( IndicatorEntity.class ) );
    }

    @Test
    @DisplayName ("받으려던 날 값이 다 오지 않았으면 , 다른 새 값을 저장해도 자료 없음")
    void notComplete(){
        Map<String,Object> result = indicatorService.save( "ECOS" , TIME , false , false , false , List.of( kospi( 4 , "2617.85" ) ) );

        assertEquals( "자료 없음" , result.get( "status" ) );
        assertEquals( 1 , result.get( "saved" ) );

        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( runCaptor.capture() );
        assertEquals( "자료 없음" , runCaptor.getValue().getStatus() );
        verify( indicatorRepository , times( 1 ) ).save( any( IndicatorEntity.class ) );
    }

    @Test
    @DisplayName ("받으려던 날 값이 이미 다 저장돼 있으면 새 값이 없어도 성공")
    void alreadyComplete(){
        when( indicatorRepository.existsByCodeAndTradeDate( "KOSPI" , LocalDate.of( 2026 , 12 , 4 ) ) ).thenReturn( true );

        Map<String,Object> result = indicatorService.save( "ECOS" , TIME , false , true , false , List.of( kospi( 4 , "2617.85" ) ) );

        assertEquals( "성공" , result.get( "status" ) );
        assertEquals( 0 , result.get( "saved" ) );
        verify( indicatorRepository , never() ).save( any( IndicatorEntity.class ) );
    }

    @Test
    @DisplayName ("다시 확인했는데 그대로 자료 없음이고 새 값도 없으면 회차 줄을 남기지 않는다")
    void recheckNothingNew(){
        when( indicatorRepository.existsByCodeAndTradeDate( "KOSPI" , LocalDate.of( 2026 , 12 , 3 ) ) ).thenReturn( true );

        Map<String,Object> result = indicatorService.save( "ECOS" , TIME , false , false , true , List.of( kospi( 3 , "2610.5" ) ) );

        assertEquals( "자료 없음" , result.get( "status" ) );
        verify( runRepository , never() ).save( any( RunEntity.class ) );
        verify( indicatorRepository , never() ).save( any( IndicatorEntity.class ) );
    }

    @Test
    @DisplayName ("다시 확인이라도 새 값이 왔거나 , 오류가 났거나 , 받으려던 날 값이 다 있으면 회차 줄을 남긴다")
    void recheckRecorded(){
        when( indicatorRepository.existsByCodeAndTradeDate( "KOSPI" , LocalDate.of( 2026 , 12 , 3 ) ) ).thenReturn( true );

    //  1. 다른 날 새 값만 왔음 ==>> 자료 없음 한 줄 ( 새 값은 그 회차 번호로 저장 )
        indicatorService.save( "ECOS" , TIME , false , false , true , List.of( kospi( 4 , "2617.85" ) ) );
    //  2. 받다가 오류 ==>> 실패 한 줄
        indicatorService.save( "ECOS" , TIME , true , false , true , List.of() );
    //  3. 새 값은 없지만 받으려던 날 값이 다 있음 ==>> 성공 한 줄
        indicatorService.save( "ECOS" , TIME , false , true , true , List.of( kospi( 3 , "2610.5" ) ) );

        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository , times( 3 ) ).save( runCaptor.capture() );
        assertEquals( "자료 없음" , runCaptor.getAllValues().get( 0 ).getStatus() );
        assertEquals( "실패" , runCaptor.getAllValues().get( 1 ).getStatus() );
        assertEquals( "성공" , runCaptor.getAllValues().get( 2 ).getStatus() );
        verify( indicatorRepository , times( 1 ) ).save( any( IndicatorEntity.class ) );
    }

}
