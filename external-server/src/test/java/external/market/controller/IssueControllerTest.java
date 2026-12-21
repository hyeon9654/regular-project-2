package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.CitationEntity;
import external.market.model.entity.IssueEntity;
import external.market.model.entity.MessageEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;
import external.market.service.IssueService;
import external.market.service.MarketJobService;
import external.market.service.TelegramService;
import external.market.service.AnalystService;

/*
    이슈 API 시험 ( T2 이슈 Top 20 , DB 대신 mock )
    서비스는 진짜 IssueService 를 쓰고 저장소와 텔레그램 서비스만 mock ( 읽기만 하므로 서버3 시황 은 부르지 않는다 )
*/

class IssueControllerTest {

    private static final String JOB = "이슈 묶기";
    private static final LocalDateTime SEVEN5 = LocalDateTime.of( 2026 , 12 , 9 , 7 , 5 );        // 12월 9일 아침 회차
    private static final LocalDateTime START = LocalDateTime.of( 2026 , 12 , 8 , 7 , 0 );         // 아침 회차 범위 시작 ( 앞 거래일 7시 )
    private static final LocalDateTime DAY = LocalDateTime.of( 2026 , 12 , 9 , 0 , 0 );           // 12월 9일 0시

    private final RunRepository runRepository = mock( RunRepository.class );
    private final IssueRepository issueRepository = mock( IssueRepository.class );
    private final CitationRepository citationRepository = mock( CitationRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final TelegramService telegramService = mock( TelegramService.class );
    private final AnalystService analystService = mock( AnalystService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new IssueController(
            new IssueService( runRepository , issueRepository , citationRepository , messageRepository , telegramService , mock( MarketJobService.class ) ) , analystService ) ).build();

//  회차 한 줄 ( 기록 일시는 BaseTime 이 채우는 값이라 시험에서는 직접 넣는다 : 예정 시각 1분 50초 뒤 )
    private RunEntity run( Long runId , String job , LocalDateTime scheduledFor , String status ){
        RunEntity run = RunEntity.builder().runId( runId ).job( job ).scheduledFor( scheduledFor ).status( status ).build();
        ReflectionTestUtils.setField( run , "createdAt" , scheduledFor.plusSeconds( 110 ) );
        return run;
    }

//  6번 회차의 이슈 한 줄
    private IssueEntity issue( Long issueId , int ranking , String title , int score ){
        return IssueEntity.builder().issueId( issueId ).runId( 6L ).ranking( ranking ).title( title )
                .summary( title + " 요약" ).sectors( "전기전자,IT 서비스" ).stocks( "" ).score( score ).build();
    }

//  이슈-원문 연결 한 줄
    private CitationEntity citation( Long issueId , Long messageId ){
        return CitationEntity.builder().issueId( issueId ).messageId( messageId ).build();
    }

//  텔레그램 글 한 줄 ( 원본 글 키 : 채널주소/글번호 )
    private MessageEntity message( Long messageId , Long channelId , LocalDateTime postedAt ){
        return MessageEntity.builder().messageId( messageId ).channelId( channelId ).runId( 3L )
                .sourceKey( "channel" + channelId + "/" + messageId ).body( "글 " + messageId ).postedAt( postedAt ).build();
    }

//  로그인한 직원은 시황에 초대된 관리자 ( 사용자 번호 1 ) , 초대 확인은 AnalystServiceTest 에서 따로 본다
    @BeforeEach
    void setUp(){
        when( analystService.findUserId() ).thenReturn( 1L );
        when( analystService.isAdmin() ).thenReturn( true );
    }

    @Test
    @DisplayName ("회차를 고르지 않으면 가장 최근에 성공한 회차 : 이슈는 순위 순서 , 이슈마다 묶은 글은 최근 글부터 , 같은 날 회차는 예정 시각마다 가장 최근 줄만")
    void findLatest() throws Exception {
    //  1. 가장 최근에 성공한 회차 6번 , 같은 7시 5분에 앞서 5번도 성공했고 16시 5분 10번은 자료 없음
        RunEntity run6 = run( 6L , JOB , SEVEN5 , "성공" );
        when( runRepository.findTopByJobAndStatusOrderByScheduledForDescRunIdDesc( JOB , "성공" ) ).thenReturn( Optional.of( run6 ) );
        when( runRepository.findByJobAndScheduledForGreaterThanEqualAndScheduledForLessThanOrderByScheduledForAscRunIdDesc( JOB , DAY , DAY.plusDays( 1 ) ) )
                .thenReturn( List.of( run6 , run( 5L , JOB , SEVEN5 , "성공" ) , run( 10L , JOB , DAY.plusHours( 16 ).plusMinutes( 5 ) , "자료 없음" ) ) );

    //  2. 이슈 2개 ( 101 번은 글 11 , 12 , 102 번은 글 13 을 묶음 ) , 글은 DB 가 최근 것부터 준다
        when( issueRepository.findByRunIdOrderByRankingAsc( 6L ) ).thenReturn( List.of(
                issue( 101L , 1 , "미 국채금리 반등" , 100 ) , issue( 102L , 2 , "반도체 수출 증가" , 80 ) ) );
        when( citationRepository.findByIssueIdIn( List.of( 101L , 102L ) ) ).thenReturn( List.of(
                citation( 101L , 11L ) , citation( 101L , 12L ) , citation( 102L , 13L ) ) );
        when( messageRepository.findByMessageIdInOrderByPostedAtDesc( List.of( 11L , 12L , 13L ) ) ).thenReturn( List.of(
                message( 12L , 2L , START.plusHours( 10 ) ) , message( 13L , 1L , START.plusHours( 5 ) ) , message( 11L , 1L , START.plusHours( 2 ) ) ) );

    //  3. 회차 범위 ( 앞 거래일 7시 ~ 7시 5분 ) 의 글 4개 , 채널 3곳
        when( telegramService.issueSince( SEVEN5 ) ).thenReturn( START );
        when( messageRepository.findByPostedAtGreaterThanEqualAndPostedAtLessThanOrderByPostedAtAsc( START , SEVEN5 ) ).thenReturn( List.of(
                message( 11L , 1L , START.plusHours( 2 ) ) , message( 13L , 1L , START.plusHours( 5 ) ) ,
                message( 12L , 2L , START.plusHours( 10 ) ) , message( 14L , 3L , START.plusHours( 11 ) ) ) );

        mockMvc.perform( get( "/api/staff/market/issues" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.runId" ).value( 6 ) )
                .andExpect( jsonPath( "$.scheduledFor" ).value( "2026-12-09T07:05:00" ) )
                .andExpect( jsonPath( "$.status" ).value( "성공" ) )
                .andExpect( jsonPath( "$.createdAt" ).value( "2026-12-09T07:06:50" ) )
                .andExpect( jsonPath( "$.messageCount" ).value( 4 ) )
                .andExpect( jsonPath( "$.channelCount" ).value( 3 ) )
                .andExpect( jsonPath( "$.rounds.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$.rounds[0].runId" ).value( 6 ) )
                .andExpect( jsonPath( "$.rounds[1].runId" ).value( 10 ) )
                .andExpect( jsonPath( "$.rounds[1].scheduledFor" ).value( "2026-12-09T16:05:00" ) )
                .andExpect( jsonPath( "$.rounds[1].status" ).value( "자료 없음" ) )
                .andExpect( jsonPath( "$.issues.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$.issues[0].issueId" ).value( 101 ) )
                .andExpect( jsonPath( "$.issues[0].ranking" ).value( 1 ) )
                .andExpect( jsonPath( "$.issues[0].title" ).value( "미 국채금리 반등" ) )
                .andExpect( jsonPath( "$.issues[0].summary" ).value( "미 국채금리 반등 요약" ) )
                .andExpect( jsonPath( "$.issues[0].sectors" ).value( "전기전자,IT 서비스" ) )
                .andExpect( jsonPath( "$.issues[0].stocks" ).value( "" ) )
                .andExpect( jsonPath( "$.issues[0].score" ).value( 100 ) )
                .andExpect( jsonPath( "$.issues[0].messages.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$.issues[0].messages[0].messageId" ).value( 12 ) )
                .andExpect( jsonPath( "$.issues[0].messages[0].sourceKey" ).value( "channel2/12" ) )
                .andExpect( jsonPath( "$.issues[0].messages[0].body" ).value( "글 12" ) )
                .andExpect( jsonPath( "$.issues[0].messages[0].postedAt" ).value( "2026-12-08T17:00:00" ) )
                .andExpect( jsonPath( "$.issues[0].messages[1].messageId" ).value( 11 ) )
                .andExpect( jsonPath( "$.issues[1].issueId" ).value( 102 ) )
                .andExpect( jsonPath( "$.issues[1].messages.length()" ).value( 1 ) )
                .andExpect( jsonPath( "$.issues[1].messages[0].messageId" ).value( 13 ) );
    }

    @Test
    @DisplayName ("앞 회차 순위 : 묶은 글이 작은 쪽의 절반 이상 겹치는 앞 회차 이슈의 순위 , 겹치는 이슈가 없으면 null ( 새 이슈 )")
    void previousRanking() throws Exception {
    //  1. 이번 회차 6번 ( 7시 5분 ) , 그 앞에 성공한 회차 4번 ( 6시 55분 )
        RunEntity run6 = run( 6L , JOB , SEVEN5 , "성공" );
        when( runRepository.findById( 6L ) ).thenReturn( Optional.of( run6 ) );
        when( runRepository.findTopByJobAndStatusAndScheduledForLessThanOrderByScheduledForDescRunIdDesc( JOB , "성공" , SEVEN5 ) )
                .thenReturn( Optional.of( run( 4L , JOB , SEVEN5.minusMinutes( 10 ) , "성공" ) ) );

    //  2. 이번 이슈 : 101 ( 글 11 , 12 ) , 102 ( 글 13 ) , 103 ( 글 14 )
        when( issueRepository.findByRunIdOrderByRankingAsc( 6L ) ).thenReturn( List.of(
                issue( 101L , 1 , "미 국채금리 반등" , 100 ) , issue( 102L , 2 , "반도체 수출 증가" , 80 ) , issue( 103L , 3 , "새로 나온 소식" , 50 ) ) );
        when( citationRepository.findByIssueIdIn( List.of( 101L , 102L , 103L ) ) ).thenReturn( List.of(
                citation( 101L , 11L ) , citation( 101L , 12L ) , citation( 102L , 13L ) , citation( 103L , 14L ) ) );
        when( messageRepository.findByMessageIdInOrderByPostedAtDesc( List.of( 11L , 12L , 13L , 14L ) ) ).thenReturn( List.of(
                message( 14L , 1L , START.plusHours( 12 ) ) , message( 12L , 2L , START.plusHours( 10 ) ) ,
                message( 13L , 1L , START.plusHours( 5 ) ) , message( 11L , 1L , START.plusHours( 2 ) ) ) );

    //  3. 앞 회차 이슈 : 1위 201 ( 글 13 , 15 ) , 2위 202 ( 글 11 ) , 3위 203 ( 글 99 )
        when( issueRepository.findByRunIdOrderByRankingAsc( 4L ) ).thenReturn( List.of(
                IssueEntity.builder().issueId( 201L ).runId( 4L ).ranking( 1 ).title( "반도체" ).score( 100 ).build() ,
                IssueEntity.builder().issueId( 202L ).runId( 4L ).ranking( 2 ).title( "국채금리" ).score( 90 ).build() ,
                IssueEntity.builder().issueId( 203L ).runId( 4L ).ranking( 3 ).title( "다른 소식" ).score( 70 ).build() ) );
        when( citationRepository.findByIssueIdIn( List.of( 201L , 202L , 203L ) ) ).thenReturn( List.of(
                citation( 201L , 13L ) , citation( 201L , 15L ) , citation( 202L , 11L ) , citation( 203L , 99L ) ) );

    //  101 은 앞 회차 2위 ( 글 11 이 작은 쪽 1개 모두 겹침 ) , 102 는 앞 회차 1위 , 103 은 새 이슈
        mockMvc.perform( get( "/api/staff/market/issues" ).param( "runId" , "6" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.previousScheduledFor" ).value( "2026-12-09T06:55:00" ) )
                .andExpect( jsonPath( "$.issues[0].previousRanking" ).value( 2 ) )
                .andExpect( jsonPath( "$.issues[1].previousRanking" ).value( 1 ) )
                .andExpect( jsonPath( "$.issues[2].previousRanking" ).doesNotExist() );
    }

    @Test
    @DisplayName ("회차 번호를 보내면 그 회차 ( 가장 최근 성공 회차는 찾지 않는다 )")
    void findByRunId() throws Exception {
        when( runRepository.findById( 5L ) ).thenReturn( Optional.of( run( 5L , JOB , SEVEN5 , "성공" ) ) );
        when( issueRepository.findByRunIdOrderByRankingAsc( 5L ) ).thenReturn( List.of( issue( 91L , 1 , "제목만 있는 이슈" , 100 ) ) );

        mockMvc.perform( get( "/api/staff/market/issues" ).param( "runId" , "5" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.runId" ).value( 5 ) )
                .andExpect( jsonPath( "$.issues.length()" ).value( 1 ) )
                .andExpect( jsonPath( "$.issues[0].issueId" ).value( 91 ) )
                .andExpect( jsonPath( "$.issues[0].messages" ).isEmpty() );

        verify( runRepository , never() ).findTopByJobAndStatusOrderByScheduledForDescRunIdDesc( anyString() , anyString() );
    }

    @Test
    @DisplayName ("자료 없음 회차는 회차 정보와 같은 날 회차만 있고 이슈는 빈 목록 ( 원문 연결은 찾지 않는다 )")
    void findNoData() throws Exception {
        RunEntity run10 = run( 10L , JOB , DAY.plusHours( 16 ).plusMinutes( 5 ) , "자료 없음" );
        when( runRepository.findById( 10L ) ).thenReturn( Optional.of( run10 ) );
        when( runRepository.findByJobAndScheduledForGreaterThanEqualAndScheduledForLessThanOrderByScheduledForAscRunIdDesc( JOB , DAY , DAY.plusDays( 1 ) ) )
                .thenReturn( List.of( run( 6L , JOB , SEVEN5 , "성공" ) , run10 ) );

        mockMvc.perform( get( "/api/staff/market/issues" ).param( "runId" , "10" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.runId" ).value( 10 ) )
                .andExpect( jsonPath( "$.status" ).value( "자료 없음" ) )
                .andExpect( jsonPath( "$.rounds.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$.issues" ).isEmpty() );

        verify( citationRepository , never() ).findByIssueIdIn( anyList() );
    }

    @Test
    @DisplayName ("성공한 회차가 아직 없거나 , 이슈 묶기가 아닌 회차거나 , 없는 번호면 빈 결과 ( 회차 번호 없음 , 목록은 비어 있음 )")
    void findEmpty() throws Exception {
        when( runRepository.findById( 3L ) ).thenReturn( Optional.of( run( 3L , "ECOS" , DAY.plusHours( 8 ) , "성공" ) ) );
        when( runRepository.findById( 99L ) ).thenReturn( Optional.empty() );

    //  1. 성공한 회차가 아직 없음 ( mock 의 기본 답 : 빈 Optional )
        mockMvc.perform( get( "/api/staff/market/issues" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.runId" ).isEmpty() )
                .andExpect( jsonPath( "$.rounds" ).isEmpty() )
                .andExpect( jsonPath( "$.issues" ).isEmpty() );

    //  2. ECOS 회차 번호 , 3. 없는 번호
        mockMvc.perform( get( "/api/staff/market/issues" ).param( "runId" , "3" ) )
                .andExpect( jsonPath( "$.runId" ).isEmpty() )
                .andExpect( jsonPath( "$.issues" ).isEmpty() );
        mockMvc.perform( get( "/api/staff/market/issues" ).param( "runId" , "99" ) )
                .andExpect( jsonPath( "$.runId" ).isEmpty() )
                .andExpect( jsonPath( "$.issues" ).isEmpty() );

        verifyNoInteractions( issueRepository , citationRepository , messageRepository , telegramService );
    }

    @Test
    @DisplayName ("시황에 초대되지 않은 직원은 403 ( DB 를 보지 않는다 )")
    void notInvited() throws Exception {
        when( analystService.findUserId() ).thenReturn( null );
        mockMvc.perform( get( "/api/staff/market/issues" ) ).andExpect( status().isForbidden() );
        mockMvc.perform( get( "/api/staff/market/issues" ).param( "runId" , "6" ) ).andExpect( status().isForbidden() );
        verifyNoInteractions( runRepository , issueRepository , citationRepository , messageRepository , telegramService );
    }

}
