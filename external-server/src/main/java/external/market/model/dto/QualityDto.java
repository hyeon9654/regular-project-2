package external.market.model.dto;

import external.market.model.entity.QualityEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    피드백 검사 기록 ( 12-15 , 서버3 시황이 보내고 T5 에 보여 준다 )
    숫자 칸을 Integer 로 둔 까닭 : JSON 에 칸이 빠지면 null 로 받아서 서비스가 틀림으로 돌려보낸다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class QualityDto {

    private Integer sentences;              // AI 가 쓴 문장 수
    private Integer dropped;                // 검사에 걸려 뺀 문장 수
    private Integer retries;                // 다시 물은 횟수
    private Integer badSources;             // 처음 답의 틀린 출처 번호 수
    private Integer badNumbers;             // 처음 답의 출처에 없는 숫자 수

//  DTO ==>> 엔티티
    public QualityEntity toEntity( Long predictionId ){
        return QualityEntity.builder()
                .predictionId( predictionId )
                .sentences( sentences )
                .dropped( dropped )
                .retries( retries )
                .badSources( badSources )
                .badNumbers( badNumbers )
                .build();
    }

//  엔티티 ==>> DTO
    public static QualityDto from( QualityEntity qualityEntity ){
        return QualityDto.builder()
                .sentences( qualityEntity.getSentences() )
                .dropped( qualityEntity.getDropped() )
                .retries( qualityEntity.getRetries() )
                .badSources( qualityEntity.getBadSources() )
                .badNumbers( qualityEntity.getBadNumbers() )
                .build();
    }
}
