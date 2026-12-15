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
    피드백 출처 ( market.footnote , 12-15 )
    AI 피드백 글 속 출처 번호마다 한 줄 ( 예 : 피드백 문장 끝의 [1,4] ==>> no 1 , no 4 줄 )
    종류 kind
        지수 : 대상일 코스피 · 코스닥 등락률 ( code KOSPI , KOSDAQ , value 등락률 )
        채점 : 총점 ( code 총점 , value 총점 )
        업종 : 근거 이슈의 업종 태그 하나의 그날 KRX 등락률 ( issue_id 근거 이슈 , code 업종:전기전자 , value 등락률 )
        후속글 : 근거 이슈 뒤에 올라온 비슷한 글 ( issue_id 근거 이슈 , message_id 원문 , similarity 유사도 , confirmed AI 가 같은 일이라고 고름 )
        그날이슈 : 대상일 16:05 이슈 ( issue_id 그 이슈 )
    예 ) 7 | 3 | 5 | 4 | 후속글 | 812 | null | null | 0.781 | true | 2026-11-30 08:41:10
    created_at ( 생성 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "footnote" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class FootnoteEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long footnoteId;                // 출처 번호

    @Column (nullable = false)
    private Long predictionId;              // 예측 번호

    @Column (nullable = false)
    private Integer no;                     // 피드백 글 속 번호 ( 예측 하나 안에서 1 부터 )

    private Long issueId;                   // 이슈 번호 ( 지수 · 채점은 없음 )

    @Column (nullable = false , length = 10)
    private String kind;                    // 종류 : 지수 , 채점 , 업종 , 후속글 , 그날이슈

    private Long messageId;                 // 원문 번호 ( 후속글만 )

    @Column (length = 30)
    private String code;                    // 항목 : KOSPI , 총점 , 업종:전기전자

    @Column (precision = 14 , scale = 3)
    private BigDecimal value;               // 값 ( 등락률 , 총점 )

    @Column (precision = 4 , scale = 3)
    private BigDecimal similarity;          // 유사도 ( 후속글만 )

    @Column (nullable = false)
    private Boolean confirmed;              // AI 확인 ( 후속글만 true 가 될 수 있다 )
}
