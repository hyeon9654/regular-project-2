package external.market.model.repository;

import java.time.LocalDate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.HolidayEntity;

//  휴장일 저장소 ( 번호가 날짜라서 JpaRepository< 엔티티 , LocalDate > )
@Repository
public interface HolidayRepository extends JpaRepository<HolidayEntity, LocalDate> {

}
