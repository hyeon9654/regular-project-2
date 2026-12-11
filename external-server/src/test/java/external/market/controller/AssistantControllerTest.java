package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import external.market.model.entity.AnalystEntity;
import external.market.model.repository.AnalystRepository;
import external.market.model.repository.BasisRepository;
import external.market.model.repository.EvaluationRepository;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.RunRepository;
import external.market.model.repository.ScoreRepository;
import external.market.service.AssistantService;
import external.market.service.PredictionService;
import external.market.service.ScoreService;
import external.market.service.TradeDayService;

/*
    AI 도우미 API 시험 ( 서버3 을 부르기 전에 돌려보내는 경우들 )
    서버3 은 아무도 듣지 않는 주소 ( 1번 포트 ) 로 두어 , 부르면 연결 실패 ==>> 502
*/

class AssistantControllerTest {

    private final AnalystRepository analystRepository = mock( AnalystRepository.class );
    private final AssistantService assistantService = new AssistantService( RestClient.create() );
    private final PredictionService predictionService = new PredictionService( analystRepository , mock( PredictionRepository.class ) ,
            mock( BasisRepository.class ) , mock( ScoreRepository.class ) , mock( EvaluationRepository.class ) , mock( IssueRepository.class ) ,
            mock( IndicatorRepository.class ) , mock( RunRepository.class ) , mock( TradeDayService.class ) , mock( ScoreService.class ) );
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
    @DisplayName ("초대되지 않은 직원 403 , 질문 모양이 틀리면 400 , 서버3 설정이 없으면 503 , 서버3 이 답하지 못하면 502")
    void refused() throws Exception {
    //  1. 질문 모양 : 빈 대화 , 맨 끝이 AI 말 , 모르는 사람 , 4000자 넘음
        ask( "{ \"messages\" : [ ] }" ).andExpect( status().isBadRequest() );
        ask( "{ \"messages\" : [ { \"who\" : \"ai\" , \"text\" : \"안녕하세요\" } ] }" ).andExpect( status().isBadRequest() );
        ask( "{ \"messages\" : [ { \"who\" : \"boss\" , \"text\" : \"질문\" } ] }" ).andExpect( status().isBadRequest() );
        ask( "{ \"messages\" : [ { \"who\" : \"me\" , \"text\" : \"" + "가".repeat( 4001 ) + "\" } ] }" ).andExpect( status().isBadRequest() );

    //  2. 서버3 설정 없음
        ask( QUESTION ).andExpect( status().isServiceUnavailable() );

    //  3. 서버3 이 꺼져 있음
        ReflectionTestUtils.setField( assistantService , "server3Url" , "http://127.0.0.1:1" );
        ReflectionTestUtils.setField( assistantService , "server3Token" , "test-token" );
        ask( QUESTION ).andExpect( status().isBadGateway() );

    //  4. 초대되지 않은 직원
        when( analystRepository.findByEmployeeId( 1L ) ).thenReturn( Optional.empty() );
        ask( QUESTION ).andExpect( status().isForbidden() );
    }
}
