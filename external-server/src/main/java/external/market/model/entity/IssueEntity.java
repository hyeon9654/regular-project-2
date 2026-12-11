package external.market.model.entity;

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
    이슈 ( market.issue )

    서버3 시황 ( ai-server/market ) 이 텔레그램 글을 비슷한 것끼리 묶은 이슈 한 개가 한 줄이다 ( 회차마다 Top 20 )
    예 ) 4 | 7 | 1 | 미 국채금리 반등, 성장주 부담 | 미 10년물 금리가 ... | 전기전자,IT 서비스 | | 100 | 2026-12-09 07:06:35
    제목 , 요약 , 업종 , 종목은 Gemini 가 만든다 ( 요약이 실패하면 제목은 대표 글 첫 줄 , 나머지는 빈칸 )
    created_at ( 생성 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "issue" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class IssueEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long issueId;                   // 이슈 번호

    @Column (nullable = false)
    private Long runId;                     // 회차 번호 ( 이슈 묶기 run )

    @Column (nullable = false)
    private Integer ranking;                // 순위 ( 1 ~ 20 )

    @Column (nullable = false , length = 200)
    private String title;                   // 제목

    @Column (columnDefinition = "text")
    private String summary;                 // 요약 ( 빈칸 가능 )

    @Column (length = 200)
    private String sectors;                 // 업종 태그 , 쉼표로 이음 ( 예 : 전기전자,IT 서비스 )

    @Column (length = 200)
    private String stocks;                  // 종목 태그 , 쉼표로 이음

    @Column (nullable = false)
    private Integer score;                  // 점수 ( 1등이 100 )

}
