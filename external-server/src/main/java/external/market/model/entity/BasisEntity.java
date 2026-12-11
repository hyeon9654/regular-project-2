package external.market.model.entity;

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
    근거 이슈 ( market.basis )
    예측 하나에 고른 이슈 1 ~ 5개가 한 줄씩 ( 순서 1번이 핵심 근거 )
    예 ) 3 | 4 | 1  ==>> 3번 예측의 1번 근거는 4번 이슈
    두 칸이 함께 키라서 @IdClass ( BasisId ) 를 쓴다 , 생성 일시 칸이 없어서 BaseTime 을 붙이지 않는다
*/

@Entity
@Table (name = "basis" , schema = "market")
@IdClass (BasisId.class)
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class BasisEntity {

    @Id
    private Long predictionId;              // 예측 번호

    @Id
    private Long issueId;                   // 이슈 번호

    @Column (nullable = false)
    private Integer position;               // 순서 ( 1 ~ 5 , 1번이 핵심 )
}
