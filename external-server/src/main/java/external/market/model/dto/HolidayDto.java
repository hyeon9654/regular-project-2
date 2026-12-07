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
