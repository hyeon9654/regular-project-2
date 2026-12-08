package external.market.model.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

import external.market.model.entity.RunEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    작업 회차 한 줄 ( 관리 화면 T6 작업 기록 )
    DB 값에 받으려던 거래일과 30분 뒤 다시 확인하는지를 붙여 보낸다
    ( 경고 줄 "ECOS 12.01 08:00 · 11.30 값이 아직 올라오지 않아 30분 뒤 다시 확인" 에 쓴다 )
    화면에 보일 이름 ( ECOS 전날 값 ) , 서버 ( 서버1 ) , 날짜 모양 ( 12.01 12:00 ) 은 직원 웹이 바꾼다
    다시 실행을 받을 때도 쓴다 ( 화면은 { runId } 만 보내고 , 나머지 칸은 null )
    받을 때는 스프링 ( Jackson 3 ) 이 @AllArgsConstructor 생성자로 이 DTO 를 만든다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class RunDto {

    private Long runId;                     // 회차 번호
    private String job;                     // 작업 : ECOS , KRX , 텔레그램 , 이슈 묶기 ...
    private LocalDateTime scheduledFor;     // 예정 시각
    private String status;                  // 결과 : 성공 , 실패 , 자료 없음
    private LocalDateTime createdAt;        // 기록 일시 ( 작업이 끝나고 저장한 시각 = 화면의 끝난 시각 )
    private LocalDate tradeDate;            // 받으려던 거래일 ( ECOS , KRX 만 : 회차 날짜의 앞 거래일 , 나머지 작업은 null )
    private Boolean recheck;                // 30분 뒤 다시 확인하는지 ( 자료 없음인 ECOS , KRX 의 오늘 가장 최근 회차 , 17시 30분 전 )

//  엔티티 ==>> DTO ( 받으려던 거래일 , 다시 확인하는지는 RunService 가 정해서 넘긴다 )
    public static RunDto from( RunEntity runEntity , LocalDate tradeDate , boolean recheck ){
        return RunDto.builder()
                .runId( runEntity.getRunId() )
                .job( runEntity.getJob() )
                .scheduledFor( runEntity.getScheduledFor() )
                .status( runEntity.getStatus() )
                .createdAt( runEntity.getCreatedAt() )
                .tradeDate( tradeDate )
                .recheck( recheck )
                .build();
    }

}
