package external.market.model.dto;

import java.time.LocalDateTime;

import external.market.model.entity.RunEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    작업 회차 한 줄 ( 관리 화면 T6 작업 기록 )
    DB 값을 그대로 보낸다
    화면에 보일 이름 ( ECOS 전날 값 ) , 서버 ( 서버1 ) , 날짜 모양 ( 12.01 12:00 ) 은 직원 웹이 바꾼다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class RunDto {

    private Long runId;                     // 회차 번호
    private String job;                     // 작업 : ECOS , KRX , 텔레그램 , 이슈 묶기 ...
    private LocalDateTime scheduledFor;     // 예정 시각
    private String status;                  // 결과 : 성공 , 실패 , 자료 없음
    private LocalDateTime createdAt;        // 기록 일시 ( 작업이 끝나고 저장한 시각 = 화면의 끝난 시각 )

//  엔티티 ==>> DTO
    public static RunDto from( RunEntity runEntity ){
        return RunDto.builder()
                .runId( runEntity.getRunId() )
                .job( runEntity.getJob() )
                .scheduledFor( runEntity.getScheduledFor() )
                .status( runEntity.getStatus() )
                .createdAt( runEntity.getCreatedAt() )
                .build();
    }

}
