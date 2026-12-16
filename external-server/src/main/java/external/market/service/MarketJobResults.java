package external.market.service;

import java.time.LocalDateTime;
import java.util.Map;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import external.ai.AiJobs;
import external.market.MarketRedis;
import external.market.model.dto.FeedbackDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.JobDto;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/*
    서버3 시황 작업 결과 저장 ( 이슈 묶기 , AI 피드백 , 12-11 서버3 담당자가 이슈 묶기로 만들고 12-14 AI 피드백을 더함 )

    [1] 1초마다 작업 큐의 Hash ( ai:jobs:종류:job:active ) 를 읽는다
        상태 SUCCEEDED ( 결과 있음 ) , FAILED ( 서버3 이 3번 다 실패 ) 면 그 결과로 DB 에 저장한다 ( 결과가 없으면 그 회차를 실패로 )
    [2] DB 저장이 끝난 뒤에만 Redis 에서 지운다 ==>> 저장하다 오류가 나면 지우지 않고 다음 1초에 다시 한다
        저장은 끝났는데 지우기 전에 서버1 이 꺼져도 , 다시 켜서 같은 결과를 또 저장할 때 같은 run 번호라 한 번만 들어간다 ( JobDto )
    [3] 부탁한 지 1시간이 넘도록 끝나지 않은 작업 ( 서버3 일꾼이 꺼져 있었음 ) 은 그 회차를 실패로 남기고 지운다
        지우지 않으면 번호 active 가 계속 차 있어서 다음 회차 부탁이 모두 거절된다 , 실패 줄은 T6 작업 기록에 보인다
    [5] 보낸 값 ( payload ) 이 깨졌거나 run 번호 , 회차 시각 , 부탁한 시각이 비어 있으면 저장할 수 없으므로 로그만 남기고 지운다 ( 12-16 )
        지우지 않으면 1초마다 같은 오류가 나고 , 1시간 검사도 못 해서 [3] 처럼 다음 회차 부탁이 모두 거절된다
        서버1 이 직접 쓴 값이라 평소엔 없고 , 사람이 Redis 에 손으로 잘못 넣었을 때 생긴다 , run 번호를 몰라 T6 에 실패 줄은 남지 않는다
    [6] @Scheduled ( fixedDelay ) : 앞 실행이 끝나고 정한 시간 ( 1초 ) 뒤에 다시 부른다
        scheduler = "aiJobResultScheduler" : 서버3 담당자가 만든 결과 전용 스레드에서 돈다 ( 07:00 텔레그램 수집 같은 시황 예약과 따로 )
*/

@Slf4j
@Component
@RequiredArgsConstructor
class MarketJobResults {

//  이 시간이 넘도록 끝나지 않은 작업은 멈춘 것으로 본다 ( 이슈 묶기는 3번 다시 해도 30분 안에 끝난다 )
    private static final long STALE_HOURS = 1;

    private final AiJobs jobs;
    private final MarketRedis marketRedis;
    private final IssueService issueService;
    private final FeedbackService feedbackService;
    private final JsonMapper jsonMapper;


//  [1] 1초마다 두 작업 확인
    @Scheduled (fixedDelayString = "${ai.jobs.result-poll-ms:1000}" , scheduler = "aiJobResultScheduler")
    void consume(){
        if( jobs.enabled() == false ){ return; }
        consume( IssueService.KIND , LocalDateTime.now( TradeDayService.SEOUL ) );
        consume( FeedbackService.KIND , LocalDateTime.now( TradeDayService.SEOUL ) );
    }


//  [2] 작업 하나 확인 ( kind : market 이슈 묶기 , market-feedback AI 피드백 , now : 지금 시각 , 시험에서 정해 줄 수 있게 받는다 )
    void consume( String kind , LocalDateTime now ){
        try{
        //  1. 작업 읽기 ( 없으면 끝 )
            Map<String,String> record = jobs.read( kind , MarketJobService.ACTIVE );
            String payload = record.get( "payload" );
            if( payload == null ){ return; }

        //  2. 보낸 값 풀기 ( 깨졌거나 꼭 있어야 할 칸이 비었으면 저장할 수 없으니 지우고 끝 , [5] )
            JobDto jobDto = read( payload , JobDto.class );
            if( jobDto == null || jobDto.getRunId() == null || jobDto.getScheduledFor() == null || jobDto.getSubmittedAt() == null ){
                log.warn( "시황 작업의 보낸 값이 깨져 저장하지 않고 지움 {}" , kind );
                marketRedis.finish( kind , MarketJobService.ACTIVE , payload );
                return;
            }

        //  3. 끝났거나 1시간 넘게 멈췄을 때만 저장 ( 아직 하는 중이면 다음 1초에 다시 본다 )
            String status = record.get( "status" );
            boolean done = "SUCCEEDED".equals( status ) || "FAILED".equals( status );
            boolean stale = jobDto.getSubmittedAt().isBefore( now.minusHours( STALE_HOURS ) );
            if( done == false && stale == false ){ return; }
            if( done == false ){ log.warn( "시황 작업이 1시간 넘게 끝나지 않아 실패로 남김 {} run {}" , kind , jobDto.getRunId() ); }

        //  4. 저장 ( 결과는 SUCCEEDED 일 때만 있다 , 결과가 없으면 실패로 남는다 )
            String result = "SUCCEEDED".equals( status ) ? record.get( "result" ) : null;
            if( kind.equals( IssueService.KIND ) ){
                issueService.applyResult( jobDto , read( result , IssueRunDto.class ) );
            }else{
                feedbackService.applyResult( jobDto , read( result , FeedbackDto.class ) );
            }

        //  5. 저장이 끝났으니 Redis 에서 지우기 ( 그사이 새 부탁으로 바뀌었으면 지우지 않는다 )
            marketRedis.finish( kind , MarketJobService.ACTIVE , payload );

        }catch( RuntimeException e ){
        //  6. Redis , DB 오류 ==>> 지우지 않고 다음 1초에 다시
            log.warn( "시황 작업 결과 저장 실패 , 다음에 다시 {} {}" , kind , e.getClass().getSimpleName() );
        }
    }


//  결과 , 보낸 값 글자 ==>> DTO ( 없거나 모양이 깨졌으면 null , 결과면 그 회차를 실패로 남기고 보낸 값이면 지운다 )
//  <T> : 돌려줄 타입을 부르는 쪽이 정한다 ( IssueRunDto.class 를 넘기면 IssueRunDto 를 돌려준다 )
    private <T> T read( String result , Class<T> type ){
        if( result == null ){ return null; }
        try{
            return jsonMapper.readValue( result , type );
        }catch( JacksonException e ){
            return null;
        }
    }

}
