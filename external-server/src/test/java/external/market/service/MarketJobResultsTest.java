package external.market.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import external.ai.AiJobs;
import external.market.MarketRedis;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.JobDto;
import tools.jackson.databind.json.JsonMapper;

/*
    작업 큐 결과 저장 시험 ( Redis , DB 대신 mock )
    12-11 서버3 담당자가 만든 시험에 12-14 AI 피드백 , 1시간 넘게 멈춘 작업을 더함
*/

class MarketJobResultsTest {

    private static final LocalDateTime ROUND = LocalDateTime.of( 2026 , 12 , 9 , 7 , 5 );
    private static final LocalDateTime NOW = LocalDateTime.of( 2026 , 12 , 9 , 7 , 10 );

    private final AiJobs jobs = mock( AiJobs.class );
    private final MarketRedis marketRedis = mock( MarketRedis.class );
    private final IssueService issueService = mock( IssueService.class );
    private final FeedbackService feedbackService = mock( FeedbackService.class );
    private final JsonMapper jsonMapper = JsonMapper.builder().findAndAddModules().build();
    private final MarketJobResults marketJobResults = new MarketJobResults( jobs , marketRedis , issueService , feedbackService , jsonMapper );

//  부탁할 때 보낸 값 ( 07:05 회차 , 부탁한 시각은 받는다 )
    private String payload( LocalDateTime submittedAt ){
        return jsonMapper.writeValueAsString( JobDto.builder().runId( 41L ).scheduledFor( ROUND ).submittedAt( submittedAt ).build() );
    }

    @Test
    @DisplayName ("DB 저장이 끝난 뒤에만 Redis 에서 지운다 ( 저장 오류면 다음에 다시 )")
    void keepsResultUntilDatabaseWriteSucceeds(){
    //  1. 성공 결과 ( 자료 없음 )
        String payload = payload( ROUND );
        when( jobs.read( "market" , "active" ) ).thenReturn( Map.of(
                "status" , "SUCCEEDED" , "payload" , payload ,
                "result" , "{\"scheduledFor\":\"2026-12-09T07:05:00\",\"status\":\"자료 없음\",\"issues\":[]}" ) );
        doThrow( new DataAccessResourceFailureException( "synthetic failure" ) ).doNothing()
                .when( issueService ).applyResult( any( JobDto.class ) , any( IssueRunDto.class ) );

    //  2. 첫 번째는 DB 오류 ==>> 지우지 않는다
        marketJobResults.consume( "market" , NOW );
        verify( marketRedis , never() ).finish( anyString() , anyString() , anyString() );

    //  3. 두 번째는 저장 ==>> 지운다
        marketJobResults.consume( "market" , NOW );
        var order = inOrder( issueService , marketRedis );
        order.verify( issueService , times( 2 ) ).applyResult( argThat( job -> job.getRunId() == 41L ) ,
                argThat( result -> "자료 없음".equals( result.getStatus() ) ) );
        order.verify( marketRedis ).finish( "market" , "active" , payload );
    }

    @Test
    @DisplayName ("3번 다 실패 ( FAILED ) 면 결과 없이 저장 ( 실패 회차 ) , AI 피드백은 FeedbackService 로")
    void failedFeedback(){
        String payload = payload( ROUND );
        when( jobs.read( "market-feedback" , "active" ) ).thenReturn( Map.of( "status" , "FAILED" , "payload" , payload ) );

        marketJobResults.consume( "market-feedback" , NOW );

        verify( feedbackService ).applyResult( argThat( job -> job.getRunId() == 41L ) , isNull() );
        verify( marketRedis ).finish( "market-feedback" , "active" , payload );
        verifyNoInteractions( issueService );
    }

    @Test
    @DisplayName ("하는 중이면 그대로 두고 , 부탁한 지 1시간이 넘었으면 실패로 남기고 지운다")
    void stale(){
    //  1. 50분째 하는 중 ==>> 그대로
        String payload = payload( NOW.minusMinutes( 50 ) );
        when( jobs.read( "market" , "active" ) ).thenReturn( Map.of( "status" , "RUNNING" , "payload" , payload ) );
        marketJobResults.consume( "market" , NOW );
        verifyNoInteractions( issueService , marketRedis );

    //  2. 61분째 줄에서 기다리는 중 ( 서버3 일꾼이 꺼져 있음 ) ==>> 실패로 남기고 지운다
        String stale = payload( NOW.minusMinutes( 61 ) );
        when( jobs.read( "market" , "active" ) ).thenReturn( Map.of( "status" , "QUEUED" , "payload" , stale ) );
        marketJobResults.consume( "market" , NOW );
        verify( issueService ).applyResult( argThat( job -> job.getRunId() == 41L ) , isNull() );
        verify( marketRedis ).finish( "market" , "active" , stale );
    }

    @Test
    @DisplayName ("작업이 없으면 아무것도 하지 않고 , 결과 모양이 깨졌으면 실패로 남긴다")
    void emptyAndBroken(){
        when( jobs.read( "market" , "active" ) ).thenReturn( Map.of() );
        marketJobResults.consume( "market" , NOW );
        verifyNoInteractions( issueService , marketRedis );

        String payload = payload( ROUND );
        when( jobs.read( "market-feedback" , "active" ) ).thenReturn( Map.of( "status" , "SUCCEEDED" , "payload" , payload , "result" , "{ 깨짐" ) );
        marketJobResults.consume( "market-feedback" , NOW );
        verify( feedbackService ).applyResult( any( JobDto.class ) , isNull() );
        verify( marketRedis ).finish( "market-feedback" , "active" , payload );
    }

    @Test
    @DisplayName ("보낸 값이 깨졌거나 run 번호가 비었으면 저장하지 않고 지운다 ( 두면 다음 회차 부탁이 모두 거절된다 )")
    void brokenPayload(){
    //  1. JSON 모양이 아님
        when( jobs.read( "market" , "active" ) ).thenReturn( Map.of( "status" , "QUEUED" , "payload" , "{ 깨짐" ) );
        marketJobResults.consume( "market" , NOW );
        verify( marketRedis ).finish( "market" , "active" , "{ 깨짐" );

    //  2. 모양은 맞지만 run 번호가 없음
        String noRun = "{\"scheduledFor\":\"2026-12-09T07:05:00\",\"submittedAt\":\"2026-12-09T07:05:00\"}";
        when( jobs.read( "market-feedback" , "active" ) ).thenReturn( Map.of( "status" , "SUCCEEDED" , "payload" , noRun , "result" , "{}" ) );
        marketJobResults.consume( "market-feedback" , NOW );
        verify( marketRedis ).finish( "market-feedback" , "active" , noRun );

    //  3. 둘 다 DB 에는 아무것도 저장하지 않는다
        verifyNoInteractions( issueService , feedbackService );
    }
}
