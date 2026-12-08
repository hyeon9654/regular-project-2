package external.market.model.entity;

import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    휴장일 ( market.holiday )

    토 , 일 말고 장이 쉬는 날 ( 공휴일 , 연말 휴장일 )
    예 ) 2026-12-25 | 성탄절
    날짜가 번호 ( @Id ) 이고 , DDL 에 created_at 이 없어서 BaseTime 을 받지 않는다
*/

@Entity
@Table (name = "holiday" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor
public class HolidayEntity {

    @Id
    private LocalDate tradeDate;            // 날짜

    @Column (nullable = false , length = 50)
    private String name;                    // 사유

}
