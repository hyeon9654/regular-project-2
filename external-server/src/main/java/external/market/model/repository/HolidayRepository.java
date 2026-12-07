package external.market.model.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.HolidayEntity;

//  휴장일 저장소 ( 번호가 날짜라서 JpaRepository< 엔티티 , LocalDate > )
@Repository
public interface HolidayRepository extends JpaRepository<HolidayEntity, LocalDate> {

//  이 날부터 앞으로 올 휴장일 ( 이 날 포함 , 날짜 순서대로 )
//  select ... where trade_date >= ? order by trade_date asc
    List<HolidayEntity> findByTradeDateGreaterThanEqualOrderByTradeDateAsc( LocalDate day );

}
