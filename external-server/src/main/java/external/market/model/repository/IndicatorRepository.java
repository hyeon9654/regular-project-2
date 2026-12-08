package external.market.model.repository;

import java.time.LocalDate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.IndicatorEntity;

//  시장 값 저장소
@Repository
public interface IndicatorRepository extends JpaRepository<IndicatorEntity, Long> {

//  이 항목의 이 거래일 값이 이미 있는지
//  메소드 이름으로 SQL 을 만들어 준다 : select ... where code = ? and trade_date = ?  ==>> 있으면 true
    boolean existsByCodeAndTradeDate( String code , LocalDate tradeDate );

}
