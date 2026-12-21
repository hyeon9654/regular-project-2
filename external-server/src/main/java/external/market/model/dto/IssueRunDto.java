package external.market.model.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    이슈 묶기 회차 한 개
    [1] 받을 때 : 서버3 시황 이 묶기를 마치고 서버1 에 보내는 결과
        { scheduledFor : "2026-12-09T07:05:00" , status : "성공" , issues : [ 이슈 ... ] }
    [2] 줄 때 : T2 이슈 Top 20 화면 ( GET /api/staff/market/issues )
        회차 번호 , 저장 시각 , 묶을 범위의 글 수와 채널 수 , 같은 날 회차들을 더 채운다
        날짜 모양 , 수집 회차 이름 ( 07:00 ) 은 직원 웹이 바꾼다

    status
        성공      : 이슈를 하나 이상 묶음
        자료 없음 : 묶을 글이 없음 ( issues 는 빈 목록 )
        실패      : 임베딩 실패 등 ( issues 는 빈 목록 )
    받을 때 오지 않는 칸은 null 로 남는다 ( 칸이 모두 Long , Integer 같은 객체라서 400 이 나지 않는다 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class IssueRunDto {

    private Long runId;                     // 회차 번호 ( 줄 때만 , 보여 줄 회차가 없으면 null )
    private LocalDateTime scheduledFor;     // 회차 시각 ( 받을 때는 서버1 이 묶기를 부탁할 때 보낸 값 그대로 )
    private String status;                  // 결과
    private LocalDateTime createdAt;        // 결과를 저장한 시각 ( 줄 때만 , 화면의 "07:06 묶음" )
    private Integer channelCount;           // 묶을 범위의 글을 올린 채널 수 ( 줄 때만 )
    private Integer messageCount;           // 묶을 범위의 글 수 ( 줄 때만 , 짧은 글 · 긴 글을 빼기 전 )
    private List<RunDto> rounds;            // 같은 날 이슈 묶기 회차들 ( 줄 때만 , 예정 시각마다 가장 최근 줄 )
    private LocalDateTime previousScheduledFor;   // 순위를 견준 앞 회차 시각 ( 줄 때만 , 12-22 , 앞에 성공한 회차가 없으면 null )
    private List<IssueDto> issues;          // 순위 순서의 이슈 목록

}
