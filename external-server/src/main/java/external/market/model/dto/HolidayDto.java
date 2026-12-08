package external.market.model.dto;

import java.time.LocalDate;

import external.market.model.entity.HolidayEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    휴장일 한 개 ( 관리 화면 T6 휴장일 )
    요일 ( 12.25 (금) ) 은 직원 웹이 날짜로 계산한다
    추가 { tradeDate : "2026-12-31" , name } 를 받을 때도 쓴다
    받을 때는 스프링 ( Jackson 3 ) 이 @AllArgsConstructor 생성자로 이 DTO 를 만든다 ( 날짜 모양이 틀리면 400 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class HolidayDto {

    private LocalDate tradeDate;            // 날짜
    private String name;                    // 사유

//  엔티티 ==>> DTO
    public static HolidayDto from( HolidayEntity holidayEntity ){
        return HolidayDto.builder()
                .tradeDate( holidayEntity.getTradeDate() )
                .name( holidayEntity.getName() )
                .build();
    }

}
