package external.market.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.ai.AiJobs;
import external.market.MarketRedis;
import external.market.model.dto.AssistantDto;
import external.market.model.entity.AnalystEntity;
import external.market.model.repository.AnalystRepository;
import external.market.model.repository.BasisRepository;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.EvaluationRepository;
import external.market.model.repository.FootnoteRepository;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.QualityRepository;
import external.market.model.repository.RunRepository;
import external.market.model.repository.ScoreRepository;
import external.market.service.AssistantService;
import external.market.service.PredictionService;
import external.market.service.ScoreService;
import external.market.service.TradeDayService;
import io.lettuce.core.RedisException;
import tools.jackson.databind.json.JsonMapper;

/*
    AI 도우미 API 시험 ( 서버3 에 묻기 전에 돌려보내는 경우들 , 작업 큐 결과 )
    Redis 대신 mock : 작업 큐 결과 칸을 정해 두고 , 질문을 넣은 뒤 지우는지 본다
*/

class AssistantControllerTest {

    private final AnalystRepository analystRepository = mock( AnalystRepository.class );
    private final AiJobs jobs = mock( AiJobs.class );
    private final MarketRedis marketRedis = mock( MarketRedis.class );
    private final AssistantService assistantService = new AssistantService( jobs , marketRedis , JsonMapper.builder().build() );
    private final PredictionService predictionService = new PredictionService( analystRepository , mock( PredictionRepository.class ) ,
            mock( BasisRepository.class ) , mock( ScoreRepository.class ) , mock( EvaluationRepository.class ) , mock( IssueRepository.class ) ,
            mock( IndicatorRepository.class ) , mock( RunRepository.class ) , mock( TradeDayService.class ) , mock( ScoreService.class ) ,
            mock( CitationRepository.class ) , mock( MessageRepository.class ) , mock( FootnoteRepository.class ) , mock( QualityRepository.class ) );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new AssistantController( assistantService , predictionService ) ).build();

    private static final String QUESTION = "{ \"messages\" : [ { \"who\" : \"me\" , \"text\" : \"오늘 예측에 참고할 이슈 알려 줘\" } ] }";

    @BeforeEach
    void setUp(){
        Jwt jwt = Jwt.withTokenValue( "test" ).header( "alg" , "none" ).subject( "1" ).claim( "role" , "STAFF" ).build();
        SecurityContextHolder.getContext().setAuthentication( new JwtAuthenticationToken( jwt ) );
        when( analystRepository.findByEmployeeId( 1L ) ).thenReturn( Optional.of(
                AnalystEntity.builder().userId( 1L ).employeeNo( "TEST-001" ).role( "관리자" ).build() ) );
    }

    @AfterEach
    void tearDown(){
        SecurityContextHolder.clearContext();
    }

    private ResultActions ask( String json ) throws Exception {
        return mockMvc.perform( post( "/api/staff/market/assistant" ).contentType( MediaType.APPLICATION_JSON ).content( json ) );
    }

    @Test
    @DisplayName ("초대되지 않은 직원 403 , 질문 모양이 틀리면 400 , 시황 Redis 설정이 없으면 503 , 서버3 이 답하지 못하거나 Redis 가 꺼져 있으면 502")
    void refused() throws Exception {
    //  1. 질문 모양 : 빈 대화 , 맨 끝이 AI 말 , 모르는 사람 , 4000자 넘음
        ask( "{ \"messages\" : [ ] }" ).andExpect( status().isBadRequest() );
        ask( "{ \"messages\" : [ { \"who\" : \"ai\" , \"text\" : \"안녕하세요\" } ] }" ).andExpect( status().isBadRequest() );
        ask( "{ \"messages\" : [ { \"who\" : \"boss\" , \"text\" : \"질문\" } ] }" ).andExpect( status().isBadRequest() );
        ask( "{ \"messages\" : [ { \"who\" : \"me\" , \"text\" : \"" + "가".repeat( 4001 ) + "\" } ] }" ).andExpect( status().isBadRequest() );

    //  2. 시황 Redis 설정 없음
        ask( QUESTION ).andExpect( status().isServiceUnavailable() );

    //  3. 서버3 이 3번 다 실패 ( FAILED ) , 답 글이 없음 ( 에이전트 오류 ) , Redis 가 꺼져 있음 ==>> 502 , 질문은 지운다
        when( jobs.enabled() ).thenReturn( true );
        when( jobs.submit( eq( "market-assistant" ) , anyString() , any() ) ).thenReturn( 1L );
        when( jobs.read( eq( "market-assistant" ) , anyString() ) ).thenReturn( Map.of( "status" , "FAILED" ) );
        ask( QUESTION ).andExpect( status().isBadGateway() );
        when( jobs.read( eq( "market-assistant" ) , anyString() ) ).thenReturn( Map.of( "status" , "SUCCEEDED" , "result" , "{\"text\":null,\"tools\":[]}" ) );
        ask( QUESTION ).andExpect( status().isBadGateway() );
        verify( marketRedis , times( 2 ) ).finish( eq( "market-assistant" ) , anyString() , anyString() );
        when( jobs.submit( eq( "market-assistant" ) , anyString() , any() ) ).thenThrow( new RedisException( "꺼짐" ) );
        ask( QUESTION ).andExpect( status().isBadGateway() );

    //  4. 초대되지 않은 직원
        when( analystRepository.findByEmployeeId( 1L ) ).thenReturn( Optional.empty() );
        ask( QUESTION ).andExpect( status().isForbidden() );
    }

    @Test
    @DisplayName ("서버3 답 : 작업 큐 결과 칸의 답과 쓴 도구를 돌려주고 , 보낸 값에는 시황 사용자 번호가 들어간다")
    void answer() throws Exception {
        when( jobs.enabled() ).thenReturn( true );
        when( jobs.submit( eq( "market-assistant" ) , anyString() , any() ) ).thenReturn( 1L );
        when( jobs.read( eq( "market-assistant" ) , anyString() ) ).thenReturn( Map.of( "status" , "QUEUED" ) , Map.of( "status" , "SUCCEEDED" ,
                "result" , "{\"text\":\"오늘은 반도체 이슈가 1위입니다\",\"tools\":[\"이슈 찾기\"]}" ) );

        ask( QUESTION ).andExpect( status().isOk() )
                .andExpect( jsonPath( "$.text" ).value( "오늘은 반도체 이슈가 1위입니다" ) )
                .andExpect( jsonPath( "$.tools[0]" ).value( "이슈 찾기" ) );
        verify( jobs ).submit( eq( "market-assistant" ) , anyString() ,
                argThat( payload -> ( (AssistantDto) payload ).getUserId() == 1L && ( (AssistantDto) payload ).getMessages().size() == 1 ) );
        verify( marketRedis ).finish( eq( "market-assistant" ) , anyString() , anyString() );
    }
}
