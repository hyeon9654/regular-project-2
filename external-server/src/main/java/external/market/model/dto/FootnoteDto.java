package external.market.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

import external.market.model.entity.FootnoteEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    피드백 출처 한 개 ( 12-15 )
    [1] 받을 때 : 서버3 시황이 보낸 출처 ( no , issueId , kind , messageId , code , value , similarity , confirmed )
    [2] 줄 때 ( T5 ) : [1] 에 원문 ( 후속글 : 채널 주소/글 번호 , 시각 , 본문 앞부분 ) , 이슈 ( 그날이슈 : 제목 , 순위 ) 를 더한다
    @Builder ( toBuilder = true ) : 엔티티에서 만든 DTO 에 원문 · 이슈 칸만 더 채울 때 쓴다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder ( toBuilder = true )
public class FootnoteDto {

    private Integer no;                     // 피드백 글 속 번호
    private Long issueId;                   // 이슈 번호 ( 지수 · 채점은 없음 )
    private String kind;                    // 지수 , 채점 , 업종 , 후속글 , 그날이슈
    private Long messageId;                 // 원문 번호 ( 후속글만 )
    private String code;                    // 항목 : KOSPI , 총점 , 업종:전기전자
    private BigDecimal value;               // 값 ( 등락률 , 총점 )
    private BigDecimal similarity;          // 유사도 ( 후속글만 )
    private Boolean confirmed;              // AI 가 같은 일이라고 고른 후속글인지

//  줄 때만 ( T5 )
    private String sourceKey;               // 원문 키 : 채널주소/글번호 ==>> https://t.me/채널주소/글번호
    private LocalDateTime postedAt;         // 원문 게시 시각
    private String body;                    // 원문 본문 앞부분
    private String title;                   // 그날이슈 제목
    private Integer ranking;                // 그날이슈 순위

//  DTO ==>> 엔티티 ( 값은 소수 셋째 자리 , 유사도는 0 ~ 1 소수 셋째 자리 )
    public FootnoteEntity toEntity( Long predictionId ){
        return FootnoteEntity.builder()
                .predictionId( predictionId )
                .no( no )
                .issueId( issueId )
                .kind( kind )
                .messageId( messageId )
                .code( code )
                .value( value == null ? null : value.setScale( 3 , RoundingMode.HALF_UP ) )
                .similarity( similarity == null ? null : similarity.setScale( 3 , RoundingMode.HALF_UP ) )
                .confirmed( Boolean.TRUE.equals( confirmed ) )
                .build();
    }

//  엔티티 ==>> DTO
    public static FootnoteDto from( FootnoteEntity footnoteEntity ){
        return FootnoteDto.builder()
                .no( footnoteEntity.getNo() )
                .issueId( footnoteEntity.getIssueId() )
                .kind( footnoteEntity.getKind() )
                .messageId( footnoteEntity.getMessageId() )
                .code( footnoteEntity.getCode() )
                .value( footnoteEntity.getValue() )
                .similarity( footnoteEntity.getSimilarity() )
                .confirmed( footnoteEntity.getConfirmed() )
                .build();
    }
}
