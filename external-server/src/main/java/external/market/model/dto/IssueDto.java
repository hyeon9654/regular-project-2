package external.market.model.dto;

import java.util.List;

import external.market.model.entity.IssueEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    이슈 한 개 ( 서버4 가 묶어서 보낸 것 )
    순위 , 점수를 int 가 아니라 Integer 로 둔 까닭 : JSON 에 칸이 빠지면 400 대신 null 로 받아서 서비스가 false 로 돌려보낸다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class IssueDto {

    private Integer ranking;                // 순위 ( 1 ~ 20 )
    private String title;                   // 제목
    private String summary;                 // 요약 ( 빈칸 가능 )
    private String sectors;                 // 업종 태그 , 쉼표로 이음 ( 빈칸 가능 )
    private String stocks;                  // 종목 태그 , 쉼표로 이음 ( 빈칸 가능 )
    private Integer score;                  // 점수 ( 1등이 100 )
    private List<Long> messageIds;          // 이 이슈로 묶은 글 번호들 ( citation 줄이 된다 )

//  DTO ==>> 엔티티 ( 어느 이슈 묶기 회차인지 run 번호를 함께 넣는다 )
    public IssueEntity toEntity( Long runId ){
        return IssueEntity.builder()
                .runId( runId )
                .ranking( ranking )
                .title( title )
                .summary( summary )
                .sectors( sectors )
                .stocks( stocks )
                .score( score )
                .build();
    }

}
