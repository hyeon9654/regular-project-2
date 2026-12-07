package com.bank.external.market;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.bank.external.common.entity.BaseTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    시장 값 ( market.indicator )

    ECOS , KRX 에서 받은 하루치 값 한 개가 한 줄이다
    예 ) KOSPI | 2026-11-26 | 2617.85 | ECOS
        업종:전기전자 | 2026-11-26 | 1.42 | KRX
    같은 항목 , 같은 거래일은 한 줄만 ( 표의 unique 제약 이름을 DDL 과 똑같이 적는다 )
*/

@Entity
@Table (name = "indicator" , schema = "market" ,
        uniqueConstraints = @UniqueConstraint (name = "uq_indicator_code_trade_date" , columnNames = { "code" , "trade_date" }))
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class IndicatorEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long indicatorId;               // 값 번호

    @Column (nullable = false)
    private Long runId;                     // 회차 번호 ( 이 값을 처음 받은 run , 팀 엔티티처럼 번호로만 둔다 )

    @Column (nullable = false , length = 30)
    private String code;                    // 항목 : KOSPI , KOSDAQ , FRGN_NET , USDKRW , KTB3Y , 업종:전기전자 ...

    @Column (nullable = false)
    private LocalDate tradeDate;            // 거래일

    @Column (nullable = false , precision = 14 , scale = 3)
    private BigDecimal value;               // 값 ( 소수 셋째 자리까지 , 국고채 3년 2.985 )

    @Column (nullable = false , length = 10)
    private String source;                  // 출처 : ECOS , KRX

}
