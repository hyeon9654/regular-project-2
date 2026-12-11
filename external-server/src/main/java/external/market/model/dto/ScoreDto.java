package external.market.model.dto;

import java.math.BigDecimal;

import external.market.model.entity.ScoreEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    채점 한 줄 ( T5 채점표의 한 줄 : 코스피 방향 | 적중 | 30.00 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ScoreDto {

    private String item;                    // 항목 : 코스피 방향 , 코스피 범위 , 코스닥 방향 , 코스닥 범위
    private String result;                  // 결과 : 적중 , 빗나감
    private BigDecimal points;              // 점수

//  엔티티 ==>> DTO
    public static ScoreDto from( ScoreEntity scoreEntity ){
        return ScoreDto.builder()
                .item( scoreEntity.getItem() )
                .result( scoreEntity.getResult() )
                .points( scoreEntity.getPoints() )
                .build();
    }
}
