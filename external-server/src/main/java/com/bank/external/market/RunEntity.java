package com.bank.external.market;

import java.time.LocalDateTime;

import com.bank.external.common.entity.BaseTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    작업 회차 ( market.run )

    수집 , 이슈 묶기 , AI 작업을 한 번 돌릴 때마다 한 줄씩 남긴다 ( 관리 화면 T6 에서 본다 )
    예 ) ECOS | 2026-11-27 08:00 | 성공 | 2026-11-27 08:00:14
    created_at ( 기록 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "run" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class RunEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long runId;                     // 회차 번호

    @Column (nullable = false , length = 20)
    private String job;                     // 작업 : ECOS , KRX , 텔레그램 , 이슈 묶기 ...

    @Column (nullable = false)
    private LocalDateTime scheduledFor;     // 예정 시각

    @Column (nullable = false , length = 10)
    private String status;                  // 결과 : 성공 , 실패 , 자료 없음

}
