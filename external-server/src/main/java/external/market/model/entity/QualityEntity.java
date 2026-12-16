package external.market.model.entity;

import external.common.entity.BaseTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    피드백 검사 ( market.quality , 12-15 )
    AI 피드백 하나를 서버3 이 검사한 기록 ( 예측 하나에 한 줄 ) , 사람 정답 없이 보는 자동 지표에 쓴다
    bad_sources , bad_numbers 는 처음 답에서 걸린 수 ( 다시 묻거나 문장을 빼기 전 ) , 저장된 글에는 틀린 출처와 출처에 없는 숫자가 없다
    예 ) 3 | 4 | 0 | 0 | 0 | 0 | 2026-11-30 08:41:10
    created_at ( 검사 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "quality" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class QualityEntity extends BaseTime {

    @Id
    private Long predictionId;              // 예측 번호

    @Column (nullable = false)
    private Integer sentences;              // AI 가 쓴 문장 수

    @Column (nullable = false)
    private Integer dropped;                // 검사에 걸려 뺀 문장 수

    @Column (nullable = false)
    private Integer retries;                // 다시 물은 횟수

    @Column (nullable = false)
    private Integer badSources;             // 처음 답의 틀린 출처 번호 수

    @Column (nullable = false)
    private Integer badNumbers;             // 처음 답의 출처에 없는 숫자 수
}
