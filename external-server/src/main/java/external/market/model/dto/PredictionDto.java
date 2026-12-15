package external.market.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import external.market.model.entity.PredictionEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    예측 한 개
    [1] 받을 때 ( T3 · T8 제출 ) : 대상일 , 방향 · 범위 , 근거 글 , 근거 이슈 번호 issueIds ( 순서대로 1 ~ 5개 )
    [2] 줄 때 ( T3 쓰던 예측 , T1 · T7 내 예측과 최근 점수 , T5 채점 · AI 피드백 ) : 저장한 값 + 채점 + 근거 이슈 평가
    [3] 서버3 시황과 주고받을 때 ( AI 피드백 ) : 줄 때는 그날 이슈 dayIssues 와 업종 값 sectors 를 더 채우고 ,
        받을 때는 predictionId , feedback , basis ( 근거 이슈마다 평가 ) , footnotes ( 출처 ) , quality ( 검사 기록 ) 만 온다
        T5 에 줄 때도 footnotes , quality 를 채운다 ( 12-15 )
    숫자 칸을 BigDecimal · Long 으로 둔 까닭 : JSON 에 칸이 빠지면 400 대신 null 로 받아서 서비스가 틀림으로 돌려보낸다
    @Builder ( toBuilder = true ) : 이미 만든 DTO 를 복사해 칸 몇 개만 더 채울 때 dto.toBuilder().칸( 값 ).build() 로 쓴다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder ( toBuilder = true )
public class PredictionDto {

    private Long predictionId;              // 예측 번호 ( 아직 제출하지 않았으면 null )
    private LocalDate targetDate;           // 대상일
    private LocalDateTime lockAt;           // 잠기는 시각 ( 대상일 9시 , T3 에 줄 때만 )

    private String kospiDir;                // 코스피 방향 : 상승 , 보합 , 하락
    private BigDecimal kospiLo;             // 코스피 범위 아래 ( 등락률 % )
    private BigDecimal kospiHi;             // 코스피 범위 위
    private String kosdaqDir;               // 코스닥 방향
    private BigDecimal kosdaqLo;            // 코스닥 범위 아래
    private BigDecimal kosdaqHi;            // 코스닥 범위 위
    private String reason;                  // 근거 글
    private List<Long> issueIds;            // 근거 이슈 번호 ( 받을 때만 , 순서대로 )
    private List<BasisDto> basis;           // 근거 이슈 ( 줄 때 , 순서대로 , 평가가 있으면 함께 )
    private LocalDateTime submittedAt;      // 제출 일시

    private BigDecimal totalScore;          // 총점 ( 채점 전에는 null )
    private LocalDateTime scoredAt;         // 채점 일시
    private List<ScoreDto> scores;          // 채점 4줄
    private BigDecimal kospiChange;         // 실제 코스피 등락률 ( % , 채점한 뒤 )
    private BigDecimal kosdaqChange;        // 실제 코스닥 등락률
    private LocalDateTime ecosAt;           // 대상일 값을 ECOS 에서 받은 회차 시각

    private String feedback;                // AI 피드백 ( 피드백 전에는 null )
    private String model;                   // 피드백한 모델
    private LocalDateTime feedbackAt;       // 피드백 일시
    private List<FootnoteDto> footnotes;    // 피드백 출처 ( 글 속 번호 순서 , 피드백 전에는 빈 목록 )
    private QualityDto quality;             // 피드백 검사 기록 ( 피드백 전에는 null )

    private List<IssueDto> dayIssues;       // 대상일 장 마감 뒤 이슈 ( 서버3 에 피드백 부탁할 때만 )
    private List<IndicatorDto> sectors;     // 대상일 KRX 업종 등락률 ( 서버3 에 피드백 부탁할 때만 )


//  DTO ==>> 엔티티 ( 처음 제출할 때 , 범위는 소수 둘째 자리까지 )
    public PredictionEntity toEntity( Long userId ){
        return PredictionEntity.builder()
                .userId( userId )
                .targetDate( targetDate )
                .kospiDir( kospiDir )
                .kospiLo( kospiLo.setScale( 2 , RoundingMode.HALF_UP ) )
                .kospiHi( kospiHi.setScale( 2 , RoundingMode.HALF_UP ) )
                .kosdaqDir( kosdaqDir )
                .kosdaqLo( kosdaqLo.setScale( 2 , RoundingMode.HALF_UP ) )
                .kosdaqHi( kosdaqHi.setScale( 2 , RoundingMode.HALF_UP ) )
                .reason( reason.trim() )
                .build();
    }


//  다시 제출할 때 ( 이미 있는 예측 줄의 값을 고친다 , @Transactional 안이라 저장은 저절로 된다 )
    public void copyTo( PredictionEntity predictionEntity ){
        predictionEntity.setKospiDir( kospiDir );
        predictionEntity.setKospiLo( kospiLo.setScale( 2 , RoundingMode.HALF_UP ) );
        predictionEntity.setKospiHi( kospiHi.setScale( 2 , RoundingMode.HALF_UP ) );
        predictionEntity.setKosdaqDir( kosdaqDir );
        predictionEntity.setKosdaqLo( kosdaqLo.setScale( 2 , RoundingMode.HALF_UP ) );
        predictionEntity.setKosdaqHi( kosdaqHi.setScale( 2 , RoundingMode.HALF_UP ) );
        predictionEntity.setReason( reason.trim() );
    }
}
