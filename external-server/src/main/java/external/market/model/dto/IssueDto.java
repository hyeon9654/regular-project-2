package external.market.model.dto;

import java.util.List;

import external.market.model.entity.IssueEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    이슈 한 개
    [1] 받을 때 : 서버3 시황 이 묶어서 보낸 것 ( 묶은 글은 번호만 messageIds )
    [2] 줄 때 : T2 이슈 Top 20 화면 ( 이슈 번호 issueId 와 묶은 글 messages 를 더 채운다 )
        태그는 DB 처럼 쉼표로 이은 글자 그대로 보내고 , 나누기는 직원 웹이 한다
    순위 , 점수를 int 가 아니라 Integer 로 둔 까닭 : JSON 에 칸이 빠지면 400 대신 null 로 받아서 서비스가 false 로 돌려보낸다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class IssueDto {

    private Long issueId;                   // 이슈 번호 ( 줄 때만 , 예측 화면에 근거로 넘긴다 )
    private Integer ranking;                // 순위 ( 1 ~ 20 )
    private String title;                   // 제목
    private String summary;                 // 요약 ( 빈칸 가능 )
    private String sectors;                 // 업종 태그 , 쉼표로 이음 ( 빈칸 가능 )
    private String stocks;                  // 종목 태그 , 쉼표로 이음 ( 빈칸 가능 )
    private Integer score;                  // 점수 ( 1등이 100 )
    private List<Long> messageIds;          // 이 이슈로 묶은 글 번호들 ( 받을 때만 , citation 줄이 된다 )
    private List<MessageDto> messages;      // 이 이슈로 묶은 글 ( 줄 때만 , 최근 글부터 , 맨 앞이 대표 글 )
    private Integer previousRanking;        // 앞 회차 순위 ( 줄 때만 , 12-22 , 앞 회차에 같은 이슈가 없으면 null = 새 이슈 )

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

//  엔티티 ==>> DTO ( T2 화면에 줄 때 , 묶은 글은 IssueService 가 찾아서 넘긴다 )
    public static IssueDto from( IssueEntity issueEntity , List<MessageDto> messages ){
        return from( issueEntity , messages , null );
    }

//  앞 회차 순위까지 ( T2 화면 , IssueService 가 앞 회차와 견줘서 넘긴다 )
    public static IssueDto from( IssueEntity issueEntity , List<MessageDto> messages , Integer previousRanking ){
        return IssueDto.builder()
                .issueId( issueEntity.getIssueId() )
                .ranking( issueEntity.getRanking() )
                .title( issueEntity.getTitle() )
                .summary( issueEntity.getSummary() )
                .sectors( issueEntity.getSectors() )
                .stocks( issueEntity.getStocks() )
                .score( issueEntity.getScore() )
                .messages( messages )
                .previousRanking( previousRanking )
                .build();
    }

}
