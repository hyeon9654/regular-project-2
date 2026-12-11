package external.market.model.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import external.market.model.entity.IndicatorEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

/*
    시장 값 한 개
    1. 바깥 API 에서 받은 값 ( DB 에 넣기 전 , 파이썬 수집기의 { "code" : 항목 , "trade_date" : 거래일 , "value" : 값 , "source" : 출처 } 와 같은 모양 )
    2. T1 오늘 화면에 보내는 값 ( DB 값 그대로 , 화면 이름 · 숫자 모양 · 앞 거래일보다 바뀐 정도는 직원 웹이 정한다 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder @ToString
public class IndicatorDto {

    private String code;                    // 항목 : KOSPI , 업종:전기전자 ...
    private LocalDate tradeDate;            // 거래일
    private BigDecimal value;               // 값
    private String source;                  // 출처 : ECOS , KRX

//  DTO ==>> 엔티티 ( 어느 회차에 받았는지 run 번호를 함께 넣는다 )
    public IndicatorEntity toEntity( Long runId ){
        return IndicatorEntity.builder()
                .runId( runId )
                .code( code )
                .tradeDate( tradeDate )
                .value( value )
                .source( source )
                .build();
    }

//  엔티티 ==>> DTO ( T1 오늘 화면에 보낼 때 )
    public static IndicatorDto from( IndicatorEntity indicatorEntity ){
        return IndicatorDto.builder()
                .code( indicatorEntity.getCode() )
                .tradeDate( indicatorEntity.getTradeDate() )
                .value( indicatorEntity.getValue() )
                .source( indicatorEntity.getSource() )
                .build();
    }

}
