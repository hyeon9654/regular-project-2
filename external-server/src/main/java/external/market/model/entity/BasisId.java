package external.market.model.entity;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    근거 이슈 ( basis ) 의 키 : 예측 번호 + 이슈 번호 ( 한 예측에 같은 이슈는 한 번만 )
    AI 근거 평가 ( evaluation ) 도 같은 두 칸이 키라서 이 클래스를 함께 쓴다
    두 칸 키를 만드는 방법은 CitationId 와 같다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @EqualsAndHashCode
public class BasisId implements Serializable {

    private Long predictionId;              // 예측 번호
    private Long issueId;                   // 이슈 번호
}
