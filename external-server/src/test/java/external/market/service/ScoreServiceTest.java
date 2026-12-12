package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import external.market.model.entity.IndicatorEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.ScoreEntity;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.RunRepository;
import external.market.model.repository.ScoreRepository;

/*
    채점 시험 ( 시트 예시 : 11.27 예측 하락 -1.5 ~ -0.2 , 하락 -2.0 ~ -0.5 ==>> 실제 -0.64 % , -1.06 % ==>> 96.8 점 )
    ArgumentCaptor : mock 에 넘어간 값을 붙잡아 꺼내 본다 ( 저장한 채점 줄 확인 )
*/

class ScoreServiceTest {

    private static final LocalDate DAY = LocalDate.of( 2026 , 11 , 27 );           // 대상일 ( 금 )
    private static final LocalDate BEFORE = LocalDate.of( 2026 , 11 , 26 );        // 앞 거래일 ( 목 )

    private final PredictionRepository predictionRepository = mock( PredictionRepository.class );
    private final ScoreRepository scoreRepository = mock( ScoreRepository.class );
    private final IndicatorRepository indicatorRepository = mock( IndicatorRepository.class );
    private final RunRepository runRepository = mock( RunRepository.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final ScoreService scoreService = new ScoreService( predictionRepository , scoreRepository , indicatorRepository , runRepository , tradeDayService );

//  지수 값 한 줄
    private Optional<IndicatorEntity> value( String code , LocalDate day , String value ){
        return Optional.of( IndicatorEntity.builder().runId( 4L ).code( code ).tradeDate( day ).value( new BigDecimal( value ) ).source( "ECOS" ).build() );
    }

//  11.27 지수 ( 코스피 2617.85 ==>> 2601.10 : -0.64 % , 코스닥 743.05 ==>> 735.17 : -1.06 % )
    private void values(){
        when( tradeDayService.previousTradeDay( DAY ) ).thenReturn( BEFORE );
        when( indicatorRepository.findByCodeAndTradeDate( "KOSPI" , BEFORE ) ).thenReturn( value( "KOSPI" , BEFORE , "2617.85" ) );
        when( indicatorRepository.findByCodeAndTradeDate( "KOSPI" , DAY ) ).thenReturn( value( "KOSPI" , DAY , "2601.10" ) );
        when( indicatorRepository.findByCodeAndTradeDate( "KOSDAQ" , BEFORE ) ).thenReturn( value( "KOSDAQ" , BEFORE , "743.05" ) );
        when( indicatorRepository.findByCodeAndTradeDate( "KOSDAQ" , DAY ) ).thenReturn( value( "KOSDAQ" , DAY , "735.17" ) );
    }

//  11.27 예측 ( 하락 -1.5 ~ -0.2 , 하락 -2.0 ~ -0.5 )
    private PredictionEntity prediction(){
        return PredictionEntity.builder().predictionId( 3L ).userId( 1L ).targetDate( DAY )
                .kospiDir( "하락" ).kospiLo( new BigDecimal( "-1.50" ) ).kospiHi( new BigDecimal( "-0.20" ) )
                .kosdaqDir( "하락" ).kosdaqLo( new BigDecimal( "-2.00" ) ).kosdaqHi( new BigDecimal( "-0.50" ) )
                .reason( "미 금리 반등" ).build();
    }

    @Test
    @DisplayName ("실제 등락률은 ( 그날 - 앞 거래일 ) ÷ 앞 거래일 × 100 , 소수 둘째 자리 , 값이 없으면 null")
    void change(){
        values();
        assertEquals( new BigDecimal( "-0.64" ) , scoreService.findChange( "KOSPI" , DAY ) );
        assertEquals( new BigDecimal( "-1.06" ) , scoreService.findChange( "KOSDAQ" , DAY ) );

        when( indicatorRepository.findByCodeAndTradeDate( "KOSPI" , DAY ) ).thenReturn( Optional.empty() );
        assertNull( scoreService.findChange( "KOSPI" , DAY ) );
    }

    @Test
    @DisplayName ("방향은 0.20% 미만이면 보합 ( 0.13 보합 , 0.20 상승 , -0.19 보합 , -0.64 하락 )")
    void direction(){
        assertEquals( "보합" , scoreService.findDirection( new BigDecimal( "0.13" ) ) );
        assertEquals( "상승" , scoreService.findDirection( new BigDecimal( "0.20" ) ) );
        assertEquals( "보합" , scoreService.findDirection( new BigDecimal( "-0.19" ) ) );
        assertEquals( "하락" , scoreService.findDirection( new BigDecimal( "-0.64" ) ) );
    }

    @Test
    @DisplayName ("범위 점수 : 폭 1%p 까지 20 , 폭 1.3 은 18.80 , 폭 1.5 는 18.00 , 6%p 부터 0")
    void rangePoints(){
        assertEquals( new BigDecimal( "20.00" ) , scoreService.findRangePoints( new BigDecimal( "0.2" ) , new BigDecimal( "1.2" ) ) );
        assertEquals( new BigDecimal( "18.80" ) , scoreService.findRangePoints( new BigDecimal( "-1.5" ) , new BigDecimal( "-0.2" ) ) );
        assertEquals( new BigDecimal( "18.00" ) , scoreService.findRangePoints( new BigDecimal( "-2.0" ) , new BigDecimal( "-0.5" ) ) );
        assertEquals( new BigDecimal( "0.00" ) , scoreService.findRangePoints( new BigDecimal( "-3" ) , new BigDecimal( "3" ) ) );
    }

    @Test
    @DisplayName ("채점 : 4줄을 저장하고 총점 96.8 ( 30 + 18.8 + 30 + 18 )")
    void scorePending(){
    //  1. 채점 안 한 예측 1개 , 대상일 값이 있음
        values();
        PredictionEntity predictionEntity = prediction();
        when( predictionRepository.findByTotalScoreIsNullOrderByTargetDateAsc() ).thenReturn( List.of( predictionEntity ) );

    //  2. 채점
        assertEquals( 1 , scoreService.scorePending() );

    //  3. 저장한 4줄
        ArgumentCaptor<ScoreEntity> captor = ArgumentCaptor.forClass( ScoreEntity.class );
        verify( scoreRepository , times( 4 ) ).save( captor.capture() );
        List<ScoreEntity> saved = captor.getAllValues();
        assertEquals( "코스피 방향" , saved.get( 0 ).getItem() );
        assertEquals( "적중" , saved.get( 0 ).getResult() );
        assertEquals( new BigDecimal( "30.00" ) , saved.get( 0 ).getPoints() );
        assertEquals( new BigDecimal( "18.80" ) , saved.get( 1 ).getPoints() );
        assertEquals( "코스닥 범위" , saved.get( 3 ).getItem() );
        assertEquals( new BigDecimal( "18.00" ) , saved.get( 3 ).getPoints() );
        assertEquals( new BigDecimal( "96.8" ) , predictionEntity.getTotalScore() );
    }

    @Test
    @DisplayName ("방향이 틀리고 범위 밖이면 빗나감 0점 , 대상일 값이 아직 없으면 채점하지 않는다")
    void missOrWait(){
    //  1. 상승으로 봤는데 -0.64 % ==>> 코스피 방향 · 범위 0
        values();
        PredictionEntity predictionEntity = PredictionEntity.builder().predictionId( 4L ).userId( 1L ).targetDate( DAY )
                .kospiDir( "상승" ).kospiLo( new BigDecimal( "0.20" ) ).kospiHi( new BigDecimal( "1.20" ) )
                .kosdaqDir( "하락" ).kosdaqLo( new BigDecimal( "-2.00" ) ).kosdaqHi( new BigDecimal( "-0.50" ) )
                .reason( "반등" ).build();
        when( predictionRepository.findByTotalScoreIsNullOrderByTargetDateAsc() ).thenReturn( List.of( predictionEntity ) );
        scoreService.scorePending();
        assertEquals( new BigDecimal( "48.0" ) , predictionEntity.getTotalScore() );

    //  2. 다음 예측은 대상일 값이 없음 ==>> 채점 0개
        PredictionEntity next = PredictionEntity.builder().predictionId( 5L ).userId( 1L ).targetDate( LocalDate.of( 2026 , 11 , 30 ) ).build();
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 11 , 30 ) ) ).thenReturn( DAY );
        when( indicatorRepository.findByCodeAndTradeDate( "KOSPI" , LocalDate.of( 2026 , 11 , 30 ) ) ).thenReturn( Optional.empty() );
        when( predictionRepository.findByTotalScoreIsNullOrderByTargetDateAsc() ).thenReturn( List.of( next ) );
        assertEquals( 0 , scoreService.scorePending() );
        assertNull( next.getTotalScore() );
    }
}
