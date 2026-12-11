package external.market.model.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import external.common.entity.BaseTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/*
    예측 ( market.prediction )
    직원 한 명이 거래일 하루에 한 줄 ( 사용자 번호 + 대상일이 겹치지 않는다 )
    예 ) 3 | 1 | 2026-11-27 | 하락 | -1.50 | -0.20 | 하락 | -2.00 | -0.50 | 미 금리 반등으로 ... | 96.8 | 코스피와 ... | 2026-11-27 08:20:00
    [1] 제출하면 생기고 , 대상일 9시 전까지는 다시 제출해서 고칠 수 있다 ( @Setter 칸 , 임시 저장은 브라우저에만 둔다 )
    [2] 총점 ( total_score ) 은 다음 거래일 ECOS 값이 오면 채점 ( ScoreService ) 이 채운다
    [3] AI 피드백 ( feedback ) 은 채점 뒤 서버3 시황이 Gemini 로 만들어 보낸다 ( FeedbackService )
    created_at ( 제출 일시 ) 은 BaseTime 이 채운다 ( 처음 제출한 시각 )
*/

@Entity
@Table (name = "prediction" , schema = "market" ,
        uniqueConstraints = @UniqueConstraint( columnNames = { "user_id" , "target_date" } ))
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class PredictionEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long predictionId;              // 예측 번호

    @Column (nullable = false)
    private Long userId;                    // 사용자 번호 ( analyst )

    @Column (nullable = false)
    private LocalDate targetDate;           // 대상일 ( 맞히려는 거래일 )

    @Setter
    @Column (nullable = false , length = 10)
    private String kospiDir;                // 코스피 방향 : 상승 , 보합 , 하락

    @Setter
    @Column (nullable = false , precision = 5 , scale = 2)
    private BigDecimal kospiLo;             // 코스피 범위 아래 ( 등락률 % )

    @Setter
    @Column (nullable = false , precision = 5 , scale = 2)
    private BigDecimal kospiHi;             // 코스피 범위 위

    @Setter
    @Column (nullable = false , length = 10)
    private String kosdaqDir;               // 코스닥 방향

    @Setter
    @Column (nullable = false , precision = 5 , scale = 2)
    private BigDecimal kosdaqLo;            // 코스닥 범위 아래

    @Setter
    @Column (nullable = false , precision = 5 , scale = 2)
    private BigDecimal kosdaqHi;            // 코스닥 범위 위

    @Setter
    @Column (nullable = false , columnDefinition = "text")
    private String reason;                  // 근거 글

    @Setter
    @Column (precision = 4 , scale = 1)
    private BigDecimal totalScore;          // 총점 ( 채점 전에는 비어 있음 , 100점 만점 )

    @Setter
    @Column (columnDefinition = "text")
    private String feedback;                // AI 피드백 ( 피드백 전에는 비어 있음 )
}
