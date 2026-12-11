package external.market.model.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    이슈-원문 연결 ( market.citation )

    이슈 하나에 묶인 텔레그램 글마다 한 줄 ( 화면에서 이슈의 원문 목록을 보여 줄 때 쓴다 )
    예 ) 4 | 15  ==>> 4번 이슈는 15번 글을 묶었다
    두 칸이 함께 키라서 @IdClass ( CitationId ) 를 쓴다 , 생성 일시 칸이 없어서 BaseTime 을 붙이지 않는다
*/

@Entity
@Table (name = "citation" , schema = "market")
@IdClass (CitationId.class)
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class CitationEntity {

    @Id
    private Long issueId;                   // 이슈 번호

    @Id
    private Long messageId;                 // 원문 번호

}
