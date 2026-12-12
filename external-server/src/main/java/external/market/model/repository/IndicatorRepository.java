package external.market.model.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.IndicatorEntity;

//  시장 값 저장소
@Repository
public interface IndicatorRepository extends JpaRepository<IndicatorEntity, Long> {

//  이 항목의 이 거래일 값이 이미 있는지
//  메소드 이름으로 SQL 을 만들어 준다 : select ... where code = ? and trade_date = ?  ==>> 있으면 true
    boolean existsByCodeAndTradeDate( String code , LocalDate tradeDate );

//  이 항목의 이 거래일 값 한 줄 ( 채점 : 그날 종가와 앞 거래일 종가 , 없으면 빈 Optional )
//  select ... where code = ? and trade_date = ?
    Optional<IndicatorEntity> findByCodeAndTradeDate( String code , LocalDate tradeDate );

//  이 항목의 최근 값 2개 ( 거래일이 늦은 것부터 , T1 오늘 : 앞 거래일보다 얼마나 바뀌었는지 )
//  select ... where code = ? order by trade_date desc limit 2
    List<IndicatorEntity> findTop2ByCodeOrderByTradeDateDesc( String code );

//  이 출처의 가장 최근 거래일 값 한 줄 ( T1 오늘 : KRX 업종 값이 가장 최근에 온 날 , 값이 하나도 없으면 빈 Optional )
//  select ... where source = ? order by trade_date desc limit 1
    Optional<IndicatorEntity> findTopBySourceOrderByTradeDateDesc( String source );

//  이 출처 , 이 거래일 값 모두 ( 값이 큰 것부터 , T1 오늘 : 업종 등락률이 높은 순서 )
//  select ... where source = ? and trade_date = ? order by value desc
    List<IndicatorEntity> findBySourceAndTradeDateOrderByValueDesc( String source , LocalDate tradeDate );

}
