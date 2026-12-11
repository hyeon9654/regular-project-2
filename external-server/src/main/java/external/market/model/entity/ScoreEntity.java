package external.market.model.entity;

import java.math.BigDecimal;

import external.common.entity.BaseTime;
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
    채점 ( market.score )
    예측 하나를 채점하면 항목 4개가 한 줄씩 생긴다 ( 코스피 방향 30 , 코스피 범위 20 , 코스닥 방향 30 , 코스닥 범위 20 )
    예 ) 9 | 3 | 코스피 범위 | 적중 | 18.80 | 2026-11-30 08:01:00
    created_at ( 채점 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "score" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ScoreEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long scoreId;                   // 채점 번호

    @Column (nullable = false)
    private Long predictionId;              // 예측 번호

    @Column (nullable = false , length = 20)
    private String item;                    // 항목 : 코스피 방향 , 코스피 범위 , 코스닥 방향 , 코스닥 범위

    @Column (nullable = false , length = 10)
    private String result;                  // 결과 : 적중 , 빗나감

    @Column (nullable = false , precision = 5 , scale = 2)
    private BigDecimal points;              // 점수
}
