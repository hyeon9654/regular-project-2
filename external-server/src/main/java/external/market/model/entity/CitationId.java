package external.market.model.entity;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    이슈-원문 연결 ( citation ) 의 키

    citation 표는 이슈 번호 + 원문 번호 두 칸이 함께 키다 ( 같은 이슈에 같은 글은 한 번만 )
    JPA 는 키가 두 칸이면 키만 담는 클래스를 따로 만들어 @IdClass 로 알려 준다
    [1] 칸 이름과 타입이 CitationEntity 의 @Id 칸과 같아야 한다
    [2] Serializable : 키를 바이트로 바꿀 수 있다는 표시 ( JPA 규칙 )
    [3] @EqualsAndHashCode : 두 키의 칸 값이 같으면 같은 키로 본다 ( JPA 가 같은 줄인지 비교할 때 쓴다 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @EqualsAndHashCode
public class CitationId implements Serializable {

    private Long issueId;                   // 이슈 번호
    private Long messageId;                 // 원문 번호

}
