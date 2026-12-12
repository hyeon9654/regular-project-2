package external.market.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.entity.IndicatorEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.RunEntity;
import external.market.model.entity.ScoreEntity;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.RunRepository;
import external.market.model.repository.ScoreRepository;

import lombok.RequiredArgsConstructor;

/*
    채점 ( 예측 화면 T3 의 채점 방식 , 100점 만점 )

    [1] 실제 등락률 = ( 그날 종가 - 앞 거래일 종가 ) ÷ 앞 거래일 종가 × 100 , 소수 둘째 자리 ( ECOS 코스피 · 코스닥 지수 )
    [2] 방향 ( 코스피 30 , 코스닥 30 ) : 등락률이 0.20% 미만이면 보합 , 아니면 상승 · 하락 ==>> 같으면 적중 30 , 다르면 빗나감 0
    [3] 범위 ( 코스피 20 , 코스닥 20 ) : 실제 등락률이 범위 안 ( 끝 포함 ) 이면 적중 , 밖이면 빗나감 0
        적중 점수는 폭이 넓을수록 깎인다 : 폭 1%p 까지 20 , 6%p 면 0 , 그 사이는 20 × ( 6 - 폭 ) ÷ 5
        예 ) -1.5 ~ -0.2 ( 폭 1.3 ) ==>> 20 × 4.7 ÷ 5 = 18.80
    [4] 총점 = 4줄 합 , 소수 둘째 자리에서 반올림 ( 예 : 30 + 18.80 + 30 + 18.00 = 96.8 )
    [5] 언제 : ECOS 가 대상일 값을 보내 준 뒤 ( 다음 거래일 8시 수집 , 늦으면 30분마다 다시 확인할 때 )
        아직 채점하지 않은 예측을 모두 보고 , 대상일 값과 앞 거래일 값이 다 있는 것만 채점한다 ( 여러 번 불러도 한 번만 채점 )

    BigDecimal : 소수를 2진수로 바꾸지 않고 10진수 그대로 계산한다 ( double 은 0.1 + 0.2 = 0.30000000000000004 )
        더하기 add , 빼기 subtract , 곱하기 multiply , 나누기 divide( 나눌 수 , 소수 자리 , 반올림 방법 )
        크기 비교 compareTo : 앞이 작으면 음수 , 같으면 0 , 크면 양수 ( 2.0 과 2.00 은 equals 로는 다르다고 나와서 compareTo 로 비교 )
        setScale( 자리 , RoundingMode.HALF_UP ) : 그 자리까지 남기고 반올림
*/

@Service
@RequiredArgsConstructor
public class ScoreService {

//  코스피 , 코스닥 지수 항목 ( ECOS 수집 IndicatorService.ECOS_CODES 와 같은 이름 )
    public static final String KOSPI = "KOSPI";
    public static final String KOSDAQ = "KOSDAQ";

//  보합 기준 ( 0.20% 미만 ) , 배점
    private static final BigDecimal FLAT = new BigDecimal( "0.20" );
    private static final BigDecimal DIRECTION_POINTS = new BigDecimal( "30" );
    private static final BigDecimal RANGE_POINTS = new BigDecimal( "20" );
    private static final BigDecimal HUNDRED = new BigDecimal( "100" );

    private final PredictionRepository predictionRepository;
    private final ScoreRepository scoreRepository;
    private final IndicatorRepository indicatorRepository;
    private final RunRepository runRepository;
    private final TradeDayService tradeDayService;


//  [1] 실제 등락률 ( % , 소수 둘째 자리 , 그날 값이나 앞 거래일 값이 아직 없으면 null )
    public BigDecimal findChange( String code , LocalDate day ){

    //  1. 그날 종가 , 앞 거래일 종가
        Optional<IndicatorEntity> today = indicatorRepository.findByCodeAndTradeDate( code , day );
        Optional<IndicatorEntity> before = indicatorRepository.findByCodeAndTradeDate( code , tradeDayService.previousTradeDay( day ) );
        if( today.isEmpty() || before.isEmpty() ){ return null; }

    //  2. ( 그날 - 앞 ) × 100 ÷ 앞
        BigDecimal todayValue = today.get().getValue();
        BigDecimal beforeValue = before.get().getValue();
        return todayValue.subtract( beforeValue ).multiply( HUNDRED ).divide( beforeValue , 2 , RoundingMode.HALF_UP );
    }


//  [2] 등락률 ==>> 방향 ( 0.20% 미만이면 보합 )
//      abs( ) : 부호를 뗀 크기 , signum( ) : 양수면 1 , 0 이면 0 , 음수면 -1
    public String findDirection( BigDecimal change ){
        if( change.abs().compareTo( FLAT ) < 0 ){ return "보합"; }
        if( change.signum() > 0 ){ return "상승"; }
        return "하락";
    }


//  [3] 범위를 맞혔을 때 점수 ( 폭 1%p 까지 20 , 6%p 면 0 )
    public BigDecimal findRangePoints( BigDecimal low , BigDecimal high ){
        BigDecimal width = high.subtract( low );
        if( width.compareTo( BigDecimal.ONE ) <= 0 ){ return RANGE_POINTS.setScale( 2 ); }
        if( width.compareTo( new BigDecimal( "6" ) ) >= 0 ){ return BigDecimal.ZERO.setScale( 2 ); }
    //  20 × ( 6 - 폭 ) ÷ 5
        return RANGE_POINTS.multiply( new BigDecimal( "6" ).subtract( width ) ).divide( new BigDecimal( "5" ) , 2 , RoundingMode.HALF_UP );
    }


//  [4] 아직 채점하지 않은 예측 채점 ( 채점한 예측 수 , MarketScheduler 가 ECOS 수집 뒤와 30분마다 부른다 )
//  @Transactional : 채점 4줄과 총점이 함께 들어가거나 함께 되돌려진다
    @Transactional
    public int scorePending(){
        int count = 0;
        for( PredictionEntity predictionEntity : predictionRepository.findByTotalScoreIsNullOrderByTargetDateAsc() ){

        //  1. 대상일 실제 등락률 ( 아직 ECOS 값이 없으면 다음에 )
            BigDecimal kospi = findChange( KOSPI , predictionEntity.getTargetDate() );
            BigDecimal kosdaq = findChange( KOSDAQ , predictionEntity.getTargetDate() );
            if( kospi == null || kosdaq == null ){ continue; }

        //  2. 4줄 채점
            Long predictionId = predictionEntity.getPredictionId();
            List<ScoreEntity> scoreEntities = new ArrayList<>();
            scoreEntities.add( direction( predictionId , "코스피 방향" , predictionEntity.getKospiDir() , kospi ) );
            scoreEntities.add( range( predictionId , "코스피 범위" , predictionEntity.getKospiLo() , predictionEntity.getKospiHi() , kospi ) );
            scoreEntities.add( direction( predictionId , "코스닥 방향" , predictionEntity.getKosdaqDir() , kosdaq ) );
            scoreEntities.add( range( predictionId , "코스닥 범위" , predictionEntity.getKosdaqLo() , predictionEntity.getKosdaqHi() , kosdaq ) );

        //  3. 저장 , 총점 ( 합을 소수 첫째 자리까지 )
            BigDecimal total = BigDecimal.ZERO;
            for( ScoreEntity scoreEntity : scoreEntities ){
                scoreRepository.save( scoreEntity );
                total = total.add( scoreEntity.getPoints() );
            }
            predictionEntity.setTotalScore( total.setScale( 1 , RoundingMode.HALF_UP ) );
            count++;
        }
        return count;
    }


//  [5] 대상일 값을 ECOS 에서 받은 회차 시각 ( T5 "ECOS 11.30 08:00" , 값이 없으면 null )
    public LocalDateTime findEcosAt( LocalDate day ){
        Optional<IndicatorEntity> optional = indicatorRepository.findByCodeAndTradeDate( KOSPI , day );
        if( optional.isEmpty() ){ return null; }
        Optional<RunEntity> run = runRepository.findById( optional.get().getRunId() );
        if( run.isEmpty() ){ return null; }
        return run.get().getScheduledFor();
    }


//  방향 한 줄 ( 맞히면 30 , 틀리면 0 )
    private ScoreEntity direction( Long predictionId , String item , String predicted , BigDecimal change ){
        boolean hit = predicted.equals( findDirection( change ) );
        return ScoreEntity.builder()
                .predictionId( predictionId )
                .item( item )
                .result( hit ? "적중" : "빗나감" )
                .points( hit ? DIRECTION_POINTS.setScale( 2 ) : BigDecimal.ZERO.setScale( 2 ) )
                .build();
    }


//  범위 한 줄 ( 범위 안이면 폭에 따른 점수 , 밖이면 0 )
    private ScoreEntity range( Long predictionId , String item , BigDecimal low , BigDecimal high , BigDecimal change ){
        boolean hit = change.compareTo( low ) >= 0 && change.compareTo( high ) <= 0;
        return ScoreEntity.builder()
                .predictionId( predictionId )
                .item( item )
                .result( hit ? "적중" : "빗나감" )
                .points( hit ? findRangePoints( low , high ) : BigDecimal.ZERO.setScale( 2 ) )
                .build();
    }
}
