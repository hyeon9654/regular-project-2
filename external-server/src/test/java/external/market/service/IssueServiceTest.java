package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.net.ConnectException;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import external.market.model.entity.RunEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;

/*
    서버3 ( 시황 ) 에 이슈 묶기를 부탁하는 시험 ( 진짜 서버3 대신 MockRestServiceServer )
    묶을 글 주기 , 결과 저장은 InternalControllerTest 에서 본다
    withException( ) : 연결 자체가 안 되는 경우 ( 서버3 이 꺼져 있음 ) 를 흉내 낸다
*/

class IssueServiceTest {

    private static final String SERVER3 = "http://127.0.0.1:8000";
    private static final String TOKEN = "test-server3-token";
    private static final LocalDateTime SEVEN5 = LocalDateTime.of( 2026 , 12 , 9 , 7 , 5 );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final IssueRepository issueRepository = mock( IssueRepository.class );
    private final CitationRepository citationRepository = mock( CitationRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final TelegramService telegramService = mock( TelegramService.class );

    private MockRestServiceServer server;
    private IssueService issueService;

    @BeforeEach
    void setUp(){
    //  1. 가짜 서버3 을 끼운 RestClient
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo( builder ).build();

    //  2. 서비스 만들고 서버3 주소와 토큰 넣기 ( 시험에는 설정 파일이 없어서 @Value 대신 직접 )
        issueService = new IssueService( runRepository , issueRepository , citationRepository , messageRepository , telegramService , builder.build() );
        ReflectionTestUtils.setField( issueService , "server3Url" , SERVER3 );
        ReflectionTestUtils.setField( issueService , "server3Token" , TOKEN );
    }

//  실패로 남긴 회차 한 줄
    private RunEntity savedRun(){
        ArgumentCaptor<RunEntity> captor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( captor.capture() );
        return captor.getValue();
    }

    @Test
    @DisplayName ("서버3 에 토큰을 붙여 회차 시각을 보내고 , 시작했다고 답하면 true ( 회차 줄은 서버3 결과가 올 때 생긴다 )")
    void start(){
        server.expect( requestTo( SERVER3 + "/market/jobs/issues" ) )
              .andExpect( method( HttpMethod.POST ) )
              .andExpect( header( "X-Market-Token" , TOKEN ) )
              .andExpect( jsonPath( "$.scheduledFor" ).value( "2026-12-09T07:05:00" ) )
              .andRespond( withSuccess( "true" , MediaType.APPLICATION_JSON ) );

        assertTrue( issueService.start( SEVEN5 ) );

        server.verify();
        verifyNoInteractions( runRepository );
    }

    @Test
    @DisplayName ("서버3 이 이미 묶는 중이라고 답하면 false , 회차 줄도 남기지 않는다")
    void startBusy(){
        server.expect( requestTo( SERVER3 + "/market/jobs/issues" ) ).andRespond( withSuccess( "false" , MediaType.APPLICATION_JSON ) );

        assertFalse( issueService.start( SEVEN5 ) );

        verifyNoInteractions( runRepository );
    }

    @Test
    @DisplayName ("서버3 이 꺼져 있으면 이 회차를 실패로 남긴다")
    void startServer3Down(){
        server.expect( requestTo( SERVER3 + "/market/jobs/issues" ) ).andRespond( withException( new ConnectException( "연결 거부" ) ) );

        assertFalse( issueService.start( SEVEN5 ) );

        RunEntity run = savedRun();
        assertEquals( "이슈 묶기" , run.getJob() );
        assertEquals( SEVEN5 , run.getScheduledFor() );
        assertEquals( "실패" , run.getStatus() );
    }

    @Test
    @DisplayName ("토큰이 틀려 서버3 이 401 로 막아도 이 회차를 실패로 남긴다")
    void startWrongToken(){
        server.expect( requestTo( SERVER3 + "/market/jobs/issues" ) ).andRespond( withUnauthorizedRequest() );

        assertFalse( issueService.start( SEVEN5 ) );

        assertEquals( "실패" , savedRun().getStatus() );
    }

    @Test
    @DisplayName ("서버3 주소나 토큰이 없으면 서버3 도 DB 도 건드리지 않는다")
    void startWithoutSetting(){
        ReflectionTestUtils.setField( issueService , "server3Token" , "" );
        assertFalse( issueService.hasServer3() );
        assertFalse( issueService.start( SEVEN5 ) );

        ReflectionTestUtils.setField( issueService , "server3Token" , TOKEN );
        ReflectionTestUtils.setField( issueService , "server3Url" , null );
        assertFalse( issueService.hasServer3() );
        assertFalse( issueService.start( SEVEN5 ) );

        server.verify();      // 보낸 요청 없음
        verifyNoInteractions( runRepository );
    }

}
