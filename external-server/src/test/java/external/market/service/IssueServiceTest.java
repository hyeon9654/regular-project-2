package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import external.market.model.dto.IssueDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.JobDto;
import external.market.model.entity.CitationEntity;
import external.market.model.entity.IssueEntity;
import external.market.model.entity.MessageEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;
import tools.jackson.databind.json.JsonMapper;

/*
    이슈 묶기 부탁 · 작업 큐 결과 저장 시험 ( DB , Redis 대신 mock )
    12-11 서버3 담당자가 만든 시험을 12-14 공부한 모양으로 고침 ( 부탁은 MarketJobService 로 옮김 )
    결과 모양 확인 시험은 12-14 옛 InternalControllerTest 에서 옮김 ( 결과 JSON 을 서버3 이 쓰는 모양 그대로 읽는다 )
*/

class IssueServiceTest {

    private static final LocalDateTime ROUND = LocalDateTime.of( 2026 , 12 , 9 , 7 , 5 );
    private static final JobDto JOB = JobDto.builder().runId( 41L ).scheduledFor( ROUND ).build();
    private static final LocalDateTime START = LocalDateTime.of( 2026 , 12 , 8 , 7 , 0 );
    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();

    private final RunRepository runRepository = mock( RunRepository.class );
    private final IssueRepository issueRepository = mock( IssueRepository.class );
    private final CitationRepository citationRepository = mock( CitationRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final MarketJobService marketJobService = mock( MarketJobService.class );
    private final IssueService issueService = new IssueService( runRepository , issueRepository , citationRepository ,
            messageRepository , mock( TelegramService.class ) , marketJobService );

//  성공 결과 ( 이슈 1개 , 글 2번 )
    private IssueRunDto success( LocalDateTime scheduledFor ){
        IssueDto issueDto = IssueDto.builder().ranking( 1 ).score( 100 ).title( "반도체" ).messageIds( List.of( 2L ) ).build();
        return IssueRunDto.builder().scheduledFor( scheduledFor ).status( "성공" ).issues( List.of( issueDto ) ).build();
    }

    @Test
    @DisplayName ("부탁 : 시황 Redis 설정 확인과 부탁을 작업 큐 종류 market 으로 넘긴다 ( 기다리지 않고 바로 돌아온다 )")
    void start(){
        when( marketJobService.enabled() ).thenReturn( true );
        when( marketJobService.submit( "market" , ROUND ) ).thenReturn( true , false );

        assertTrue( issueService.hasJobQueue() );
        assertTrue( issueService.start( ROUND ) );
        assertFalse( issueService.start( ROUND ) );
        verifyNoInteractions( runRepository , issueRepository , citationRepository );
    }

    @Test
    @DisplayName ("작업 큐 결과 : 미리 받은 번호로 run 한 줄 , 같은 결과가 두 번 와도 이슈 · 원문 연결은 한 번만")
    void replay(){
    //  1. 첫 번째는 넣음 , 두 번째는 이미 있음
        when( marketJobService.insertRun( 41L , IssueService.JOB , ROUND , "성공" ) ).thenReturn( true , false );
        when( messageRepository.findAllById( any() ) ).thenReturn( List.of( mock( MessageEntity.class ) ) );
        IssueEntity saved = mock( IssueEntity.class );
        when( saved.getIssueId() ).thenReturn( 12L );
        when( issueRepository.save( any() ) ).thenReturn( saved );

    //  2. 같은 결과 두 번
        issueService.applyResult( JOB , success( ROUND ) );
        issueService.applyResult( JOB , success( ROUND ) );

    //  3. 한 번만 저장 , 새 번호로 run 을 넣지 않는다
        verify( issueRepository ).save( any() );
        verify( citationRepository ).save( any() );
        verify( runRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("작업 큐 결과가 없거나 ( 3번 다 실패 ) , 회차 시각이 다르거나 , 모양이 틀리면 그 번호로 실패를 남긴다")
    void failed(){
        when( marketJobService.insertRun( 41L , IssueService.JOB , ROUND , "실패" ) ).thenReturn( true );

        issueService.applyResult( JOB , null );
        issueService.applyResult( JOB , success( ROUND.plusHours( 9 ) ) );
        issueService.applyResult( JOB , IssueRunDto.builder().scheduledFor( ROUND ).status( "성공" ).build() );

        verify( marketJobService , times( 3 ) ).insertRun( 41L , IssueService.JOB , ROUND , "실패" );
        verify( issueRepository , never() ).save( any() );
    }

//  서버3 이 쓴 결과 JSON ==>> 저장 ( 저장했으면 true )
    private boolean save( String json ){
        return issueService.save( JSON.readValue( json , IssueRunDto.class ) );
    }

//  DB 에 있는 글 한 개
    private MessageEntity message( long messageId ){
        return MessageEntity.builder().messageId( messageId ).channelId( 2L ).runId( 3L ).sourceKey( "channel/" + messageId ).body( "금리" ).postedAt( START ).build();
    }

    @Test
    @DisplayName ("묶은 결과를 회차 1줄 , 이슈 , 이슈-원문 연결로 저장한다 ( 한 이슈에 같은 글 번호가 두 번 와도 한 줄 )")
    void saveResult(){
    //  1. 15 , 16 , 17 번 글이 DB 에 있다
        when( messageRepository.findAllById( anyIterable() ) ).thenReturn( List.of( message( 15L ) , message( 16L ) , message( 17L ) ) );

    //  2. 저장하면 번호가 정해진다 ( 회차 7 , 이슈 40 , 41 )
        when( runRepository.save( any( RunEntity.class ) ) ).thenReturn( RunEntity.builder().runId( 7L ).build() );
        when( issueRepository.save( any( IssueEntity.class ) ) ).thenReturn(
                IssueEntity.builder().issueId( 40L ).build() , IssueEntity.builder().issueId( 41L ).build() );

        assertTrue( save( """
                { "scheduledFor" : "2026-12-09T07:05:00" , "status" : "성공" , "issues" : [
                  { "ranking" : 1 , "title" : "미 국채금리 반등, 성장주 부담" , "summary" : "미 10년물 금리가 4.4%를 다시 넘음." ,
                    "sectors" : "전기전자,IT 서비스" , "stocks" : null , "score" : 100 , "messageIds" : [ 15 , 16 , 15 ] } ,
                  { "ranking" : 2 , "title" : "반도체 장비 수출 통제" , "summary" : null ,
                    "sectors" : null , "stocks" : "삼성전자" , "score" : 62 , "messageIds" : [ 17 ] } ] }
                """ ) );

    //  3. 회차 한 줄 : 이슈 묶기 , 7시 5분 , 성공
        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( runCaptor.capture() );
        assertEquals( "이슈 묶기" , runCaptor.getValue().getJob() );
        assertEquals( ROUND , runCaptor.getValue().getScheduledFor() );
        assertEquals( "성공" , runCaptor.getValue().getStatus() );

    //  4. 이슈 두 줄 ( 회차 번호 7 을 함께 넣는다 )
        ArgumentCaptor<IssueEntity> issueCaptor = ArgumentCaptor.forClass( IssueEntity.class );
        verify( issueRepository , times( 2 ) ).save( issueCaptor.capture() );
        IssueEntity first = issueCaptor.getAllValues().get( 0 );
        assertEquals( 7L , first.getRunId() );
        assertEquals( 1 , first.getRanking() );
        assertEquals( "미 국채금리 반등, 성장주 부담" , first.getTitle() );
        assertEquals( "전기전자,IT 서비스" , first.getSectors() );
        assertNull( first.getStocks() );
        assertEquals( 100 , first.getScore() );

    //  5. 이슈-원문 연결 세 줄 : 40-15 , 40-16 , 41-17 ( 40-15 는 한 번만 )
        ArgumentCaptor<CitationEntity> citationCaptor = ArgumentCaptor.forClass( CitationEntity.class );
        verify( citationRepository , times( 3 ) ).save( citationCaptor.capture() );
        List<String> pairs = new ArrayList<>();
        for( CitationEntity citation : citationCaptor.getAllValues() ){
            pairs.add( citation.getIssueId() + "-" + citation.getMessageId() );
        }
        assertEquals( List.of( "40-15" , "40-16" , "41-17" ) , pairs );
    }

    @Test
    @DisplayName ("자료 없음 , 실패는 이슈 없이 회차 한 줄만 남긴다")
    void saveNoIssue(){
        when( runRepository.save( any( RunEntity.class ) ) ).thenReturn( RunEntity.builder().runId( 8L ).build() );

        assertTrue( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"자료 없음\" , \"issues\" : [ ] }" ) );
        assertTrue( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"실패\" }" ) );

        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository , times( 2 ) ).save( runCaptor.capture() );
        assertEquals( "자료 없음" , runCaptor.getAllValues().get( 0 ).getStatus() );
        assertEquals( "실패" , runCaptor.getAllValues().get( 1 ).getStatus() );
        verify( issueRepository , never() ).save( any( IssueEntity.class ) );
    }

    @Test
    @DisplayName ("결과 모양이 틀리면 아무것도 저장하지 않고 false")
    void saveRefused(){
        String issue99 = "{ \"ranking\" : 1 , \"title\" : \"금리\" , \"score\" : 100 , \"messageIds\" : [ 99 ] }";
        String noMessage = "{ \"ranking\" : 1 , \"title\" : \"금리\" , \"score\" : 100 , \"messageIds\" : [ ] }";
        String noTitle = "{ \"ranking\" : 1 , \"title\" : \" \" , \"score\" : 100 , \"messageIds\" : [ 15 ] }";

    //  1. 성공인데 이슈가 없음 , 자료 없음인데 이슈가 있음
        assertFalse( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ ] }" ) );
        assertFalse( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"자료 없음\" , \"issues\" : [ " + issue99 + " ] }" ) );

    //  2. 없는 결과 이름 , 회차 시각 없음
        assertFalse( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"완료\" , \"issues\" : [ ] }" ) );
        assertFalse( save( "{ \"status\" : \"자료 없음\" , \"issues\" : [ ] }" ) );

    //  3. DB 에 없는 글 번호 ( 99 ) , 묶은 글이 없는 이슈 , 빈 제목
        when( messageRepository.findAllById( anyIterable() ) ).thenReturn( List.of() );
        assertFalse( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ " + issue99 + " ] }" ) );
        assertFalse( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ " + noMessage + " ] }" ) );
        assertFalse( save( "{ \"scheduledFor\" : \"2026-12-09T07:05:00\" , \"status\" : \"성공\" , \"issues\" : [ " + noTitle + " ] }" ) );

        verify( runRepository , never() ).save( any( RunEntity.class ) );
        verify( issueRepository , never() ).save( any( IssueEntity.class ) );
        verify( citationRepository , never() ).save( any( CitationEntity.class ) );
    }
}
