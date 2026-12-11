package external.market.model.entity;

import external.common.entity.BaseTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    AI 근거 평가 ( market.evaluation )
    AI 피드백 작업이 근거 이슈 ( basis ) 한 줄마다 남기는 판정 ( 키도 basis 와 같다 , 전체 피드백 글은 prediction.feedback )
    예 ) 3 | 4 | 일어남 | 주원인 | 금리 반등에 전기전자 1.10% 하락 ... | gemini-3.5-flash-lite | 2026-11-30 08:41:10
    created_at ( 평가 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "evaluation" , schema = "market")
@IdClass (BasisId.class)
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class EvaluationEntity extends BaseTime {

    @Id
    private Long predictionId;              // 예측 번호

    @Id
    private Long issueId;                   // 이슈 번호

    @Column (nullable = false , length = 10)
    private String fact;                    // 사실 : 일어남 , 안 일어남 , 알 수 없음

    @Column (nullable = false , length = 10)
    private String impact;                  // 영향 : 주원인 , 일부 , 무관

    @Column (nullable = false , columnDefinition = "text")
    private String reason;                  // 판단 이유

    @Column (nullable = false , length = 50)
    private String model;                   // 평가한 모델 이름
}
