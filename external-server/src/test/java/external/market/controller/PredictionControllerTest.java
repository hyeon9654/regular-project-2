package external.market.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.AnalystEntity;
import external.market.model.entity.BasisEntity;
import external.market.model.entity.EvaluationEntity;
import external.market.model.entity.FootnoteEntity;
import external.market.model.entity.IssueEntity;
import external.market.model.entity.MessageEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.QualityEntity;
import external.market.model.entity.ScoreEntity;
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
import external.market.service.PredictionService;
import external.market.service.ScoreService;
import external.market.service.TradeDayService;
import external.market.service.AnalystService;

/*
    예측 API 시험 ( T3 · T8 예측 작성 , T1 · T7 · T5 최근 예측 , DB 대신 mock )
    로그인 : 직원 토큰을 흉내 내서 SecurityContextHolder 에 넣는다 ( 직원 번호 1 = TEST-001 )
        Jwt.withTokenValue( ... ) : 시험용 토큰 값 , subject 가 직원 번호 , role 이 STAFF
*/

class PredictionControllerTest {

    private static final LocalDate DAY = LocalDate.of( 2026 , 11 , 27 );                       // 금요일
    private static final LocalDateTime BEFORE_LOCK = LocalDateTime.of( 2026 , 11 , 27 , 8 , 14 );
    private static final LocalDateTime AFTER_LOCK = LocalDateTime.of( 2026 , 11 , 27 , 9 , 0 );
    private static final LocalDate MONDAY = LocalDate.of( 2026 , 11 , 30 );

    private final AnalystRepository analystRepository = mock( AnalystRepository.class );
    private final PredictionRepository predictionRepository = mock( PredictionRepository.class );
    private final BasisRepository basisRepository = mock( BasisRepository.class );
    private final ScoreRepository scoreRepository = mock( ScoreRepository.class );
    private final EvaluationRepository evaluationRepository = mock( EvaluationRepository.class );
    private final IssueRepository issueRepository = mock( IssueRepository.class );
    private final IndicatorRepository indicatorRepository = mock( IndicatorRepository.class );
    private final RunRepository runRepository = mock( RunRepository.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final ScoreService scoreService = mock( ScoreService.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final FootnoteRepository footnoteRepository = mock( FootnoteRepository.class );
    private final QualityRepository qualityRepository = mock( QualityRepository.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new PredictionController( new PredictionService(
            predictionRepository , basisRepository , scoreRepository , evaluationRepository ,
            issueRepository , indicatorRepository , runRepository , tradeDayService , scoreService ,
            mock( CitationRepository.class ) , messageRepository , footnoteRepository , qualityRepository ) , new AnalystService( analystRepository ) ) ).build();

//  제출하는 값 ( 시트 예시 : 하락 -1.5 ~ -0.2 , 하락 -2.0 ~ -0.5 , 근거 이슈 4 , 5 , 6 )
    private static final String SUBMIT = """
            { "targetDate" : "2026-11-27" , "kospiDir" : "하락" , "kospiLo" : -1.5 , "kospiHi" : -0.2 ,
              "kosdaqDir" : "하락" , "kosdaqLo" : -2.0 , "kosdaqHi" : -0.5 ,
              "reason" : " 미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄 " , "issueIds" : [ 4 , 5 , 6 ] }
            """;

    @BeforeEach
    void setUp(){
    //  1. 직원 번호 1 로그인 , 시황 사용자 1번으로 초대됨
        Jwt jwt = Jwt.withTokenValue( "test" ).header( "alg" , "none" ).subject( "1" ).claim( "role" , "STAFF" ).build();
        SecurityContextHolder.getContext().setAuthentication( new JwtAuthenticationToken( jwt ) );
        when( analystRepository.findByEmployeeId( 1L ) ).thenReturn( Optional.of(
                AnalystEntity.builder().userId( 1L ).employeeNo( "TEST-001" ).role( "관리자" ).build() ) );

    //  2. 지금은 11.27 ( 금 ) 8시 14분 , 거래일
        when( tradeDayService.nowMinute() ).thenReturn( BEFORE_LOCK );
        when( tradeDayService.isTradeDay( DAY ) ).thenReturn( true );
        when( tradeDayService.nextTradeDay( DAY ) ).thenReturn( MONDAY );

    //  3. 이슈 4 , 5 , 6 은 DB 에 있음
        when( issueRepository.findAllById( List.of( 4L , 5L , 6L ) ) ).thenReturn( List.of( issue( 4L , 1 ) , issue( 5L , 2 ) , issue( 6L , 3 ) ) );

    //  4. 새로 저장하면 예측 번호 3
        when( predictionRepository.save( any( PredictionEntity.class ) ) ).thenAnswer( ( call ) -> {
            PredictionEntity saved = call.getArgument( 0 );
            ReflectionTestUtils.setField( saved , "predictionId" , 3L );
            return saved;
        } );
    }

//  시험이 끝나면 로그인을 지운다 ( 다른 시험에 남지 않게 )
    @AfterEach
    void tearDown(){
        SecurityContextHolder.clearContext();
    }

    private IssueEntity issue( Long issueId , int ranking ){
        return IssueEntity.builder().issueId( issueId ).runId( 3L ).ranking( ranking ).title( "이슈 " + issueId ).summary( "요약 " + issueId ).score( 90 ).build();
    }

    private ResultActions submit( String json ) throws Exception {
        return mockMvc.perform( post( "/api/staff/market/predictions" ).contentType( MediaType.APPLICATION_JSON ).content( json ) );
    }

    @Test
    @DisplayName ("시황에 초대되지 않은 직원은 403")
    void notInvited() throws Exception {
        when( analystRepository.findByEmployeeId( 1L ) ).thenReturn( Optional.empty() );
        mockMvc.perform( get( "/api/staff/market/predictions/now" ) ).andExpect( status().isForbidden() );
        submit( SUBMIT ).andExpect( status().isForbidden() );
        mockMvc.perform( get( "/api/staff/market/predictions" ) ).andExpect( status().isForbidden() );
        verify( predictionRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("지금 쓰는 예측 : 9시 전이면 오늘 , 9시부터는 다음 거래일 ( 아직 제출 안 함 )")
    void findNow() throws Exception {
        mockMvc.perform( get( "/api/staff/market/predictions/now" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.targetDate" ).value( "2026-11-27" ) )
                .andExpect( jsonPath( "$.lockAt" ).value( "2026-11-27T09:00:00" ) )
                .andExpect( jsonPath( "$.predictionId" ).doesNotExist() );

        when( tradeDayService.nowMinute() ).thenReturn( AFTER_LOCK );
        mockMvc.perform( get( "/api/staff/market/predictions/now" ) )
                .andExpect( jsonPath( "$.targetDate" ).value( "2026-11-30" ) );
    }

    @Test
    @DisplayName ("처음 제출 : 예측 한 줄 ( 범위는 소수 둘째 자리 , 근거 글 앞뒤 빈칸 뺌 ) + 근거 이슈 3줄 ( 순서 1 , 2 , 3 )")
    void submitNew() throws Exception {
        submit( SUBMIT ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

        ArgumentCaptor<PredictionEntity> prediction = ArgumentCaptor.forClass( PredictionEntity.class );
        verify( predictionRepository ).save( prediction.capture() );
        assertEquals( 1L , prediction.getValue().getUserId() );
        assertEquals( new BigDecimal( "-1.50" ) , prediction.getValue().getKospiLo() );
        assertEquals( "미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄" , prediction.getValue().getReason() );

        ArgumentCaptor<BasisEntity> basis = ArgumentCaptor.forClass( BasisEntity.class );
        verify( basisRepository , times( 3 ) ).save( basis.capture() );
        assertEquals( 3L , basis.getAllValues().get( 0 ).getPredictionId() );
        assertEquals( 4L , basis.getAllValues().get( 0 ).getIssueId() );
        assertEquals( 1 , basis.getAllValues().get( 0 ).getPosition() );
        assertEquals( 6L , basis.getAllValues().get( 2 ).getIssueId() );
        assertEquals( 3 , basis.getAllValues().get( 2 ).getPosition() );
        verify( basisRepository , never() ).deleteByPredictionId( any() );
    }

    @Test
    @DisplayName ("다시 제출 : 있던 줄의 값을 고치고 근거 이슈를 지운 뒤 새로 넣는다")
    void submitAgain() throws Exception {
        PredictionEntity old = PredictionEntity.builder().predictionId( 3L ).userId( 1L ).targetDate( DAY )
                .kospiDir( "상승" ).kospiLo( BigDecimal.ZERO ).kospiHi( BigDecimal.ONE )
                .kosdaqDir( "상승" ).kosdaqLo( BigDecimal.ZERO ).kosdaqHi( BigDecimal.ONE ).reason( "처음 생각" ).build();
        when( predictionRepository.findByUserIdAndTargetDate( 1L , DAY ) ).thenReturn( Optional.of( old ) );

        submit( SUBMIT ).andExpect( content().string( "true" ) );

        assertEquals( "하락" , old.getKospiDir() );
        assertEquals( new BigDecimal( "-0.50" ) , old.getKosdaqHi() );
        verify( predictionRepository , never() ).save( any() );
        verify( basisRepository ).deleteByPredictionId( 3L );
        verify( basisRepository ).flush();
        verify( basisRepository , times( 3 ) ).save( any( BasisEntity.class ) );
    }

    @Test
    @DisplayName ("9시가 지났으면 ( 대상일이 다음 거래일로 바뀜 ) 그 날짜 예측은 고칠 수 없다")
    void locked() throws Exception {
        when( tradeDayService.nowMinute() ).thenReturn( AFTER_LOCK );
        submit( SUBMIT ).andExpect( content().string( "false" ) );
        verify( basisRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("틀린 값은 false : 방향 , 아래가 위보다 큼 , 범위 30% 넘음 , 빈 근거 글 , 근거 이슈 0개 · 6개 · 겹침 · 없는 이슈 , 빠진 칸")
    void wrong() throws Exception {
        submit( SUBMIT.replace( "\"kospiDir\" : \"하락\"" , "\"kospiDir\" : \"내림\"" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "\"kospiLo\" : -1.5" , "\"kospiLo\" : 1.5" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "\"kosdaqLo\" : -2.0" , "\"kosdaqLo\" : -31" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( " 미 금리 반등으로 전기전자가 약하고 지수도 내릴 것으로 봄 " , "  " ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "[ 4 , 5 , 6 ]" , "[ ]" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "[ 4 , 5 , 6 ]" , "[ 1 , 2 , 3 , 4 , 5 , 6 ]" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "[ 4 , 5 , 6 ]" , "[ 4 , 4 ]" ) ).andExpect( content().string( "false" ) );
        when( issueRepository.findAllById( List.of( 4L , 99L ) ) ).thenReturn( List.of( issue( 4L , 1 ) ) );
        submit( SUBMIT.replace( "[ 4 , 5 , 6 ]" , "[ 4 , 99 ]" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "\"kospiHi\" : -0.2 ," , "" ) ).andExpect( content().string( "false" ) );
        submit( SUBMIT.replace( "\"kosdaqDir\" : \"하락\" ," , "" ) ).andExpect( content().string( "false" ) );

        verify( predictionRepository , never() ).save( any() );
        verify( basisRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("최근 예측 : 근거 이슈 ( 순서 , 제목 , 순위 , AI 평가 ) , 채점 4줄 , 실제 등락률 , AI 피드백")
    void findRecent() throws Exception {
    //  1. 채점 · 피드백까지 끝난 11.27 예측
        PredictionEntity prediction = PredictionEntity.builder().predictionId( 3L ).userId( 1L ).targetDate( DAY )
                .kospiDir( "하락" ).kospiLo( new BigDecimal( "-1.50" ) ).kospiHi( new BigDecimal( "-0.20" ) )
                .kosdaqDir( "하락" ).kosdaqLo( new BigDecimal( "-2.00" ) ).kosdaqHi( new BigDecimal( "-0.50" ) )
                .reason( "미 금리 반등" ).totalScore( new BigDecimal( "96.8" ) ).feedback( "모두 맞힘" ).build();
        ReflectionTestUtils.setField( prediction , "createdAt" , LocalDateTime.of( 2026 , 11 , 27 , 8 , 20 ) );
        when( predictionRepository.findTop5ByUserIdOrderByTargetDateDesc( 1L ) ).thenReturn( List.of( prediction ) );

    //  2. 근거 이슈 2개 , 1번만 평가가 있음 ( 원래는 둘 다 있지만 빈칸도 보려고 )
        when( basisRepository.findByPredictionIdOrderByPositionAsc( 3L ) ).thenReturn( List.of(
                BasisEntity.builder().predictionId( 3L ).issueId( 4L ).position( 1 ).build() ,
                BasisEntity.builder().predictionId( 3L ).issueId( 5L ).position( 2 ).build() ) );
        when( issueRepository.findById( 4L ) ).thenReturn( Optional.of( issue( 4L , 1 ) ) );
        when( issueRepository.findById( 5L ) ).thenReturn( Optional.of( issue( 5L , 2 ) ) );
        EvaluationEntity evaluation = EvaluationEntity.builder().predictionId( 3L ).issueId( 4L ).fact( "후속 글 있음" ).impact( "원인 언급" )
                .reason( "금리 반등에 전기전자 하락" ).model( "gemini-3.5-flash-lite" ).build();
        ReflectionTestUtils.setField( evaluation , "createdAt" , LocalDateTime.of( 2026 , 11 , 30 , 8 , 41 ) );
        when( evaluationRepository.findByPredictionId( 3L ) ).thenReturn( List.of( evaluation ) );

    //  12-15 출처 2개 ( 지수 , 후속글 ) 와 검사 기록 , 후속글에는 원문 링크 키와 앞부분이 붙는다
        when( footnoteRepository.findByPredictionIdOrderByNoAsc( 3L ) ).thenReturn( List.of(
                FootnoteEntity.builder().predictionId( 3L ).no( 1 ).kind( "지수" ).code( "KOSPI" ).value( new BigDecimal( "-0.640" ) ).confirmed( false ).build() ,
                FootnoteEntity.builder().predictionId( 3L ).no( 2 ).issueId( 4L ).kind( "후속글" ).messageId( 812L )
                        .similarity( new BigDecimal( "0.781" ) ).confirmed( true ).build() ) );
        when( messageRepository.findById( 812L ) ).thenReturn( Optional.of( MessageEntity.builder().messageId( 812L ).sourceKey( "eqmirae/9001" )
                .body( "미 금리 반등에 전기전자 약세 마감" ).postedAt( LocalDateTime.of( 2026 , 11 , 27 , 15 , 40 ) ).build() ) );
        when( qualityRepository.findById( 3L ) ).thenReturn( Optional.of( QualityEntity.builder().predictionId( 3L )
                .sentences( 4 ).dropped( 1 ).retries( 1 ).badSources( 0 ).badNumbers( 2 ).build() ) );

    //  3. 채점 4줄 , 실제 등락률 , ECOS 시각
        ScoreEntity score = ScoreEntity.builder().predictionId( 3L ).item( "코스피 방향" ).result( "적중" ).points( new BigDecimal( "30.00" ) ).build();
        ReflectionTestUtils.setField( score , "createdAt" , LocalDateTime.of( 2026 , 11 , 30 , 8 , 1 ) );
        when( scoreRepository.findByPredictionIdOrderByScoreIdAsc( 3L ) ).thenReturn( List.of( score ) );
        when( scoreService.findChange( "KOSPI" , DAY ) ).thenReturn( new BigDecimal( "-0.64" ) );
        when( scoreService.findChange( "KOSDAQ" , DAY ) ).thenReturn( new BigDecimal( "-1.06" ) );
        when( scoreService.findEcosAt( DAY ) ).thenReturn( LocalDateTime.of( 2026 , 11 , 30 , 8 , 0 ) );

        mockMvc.perform( get( "/api/staff/market/predictions" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$[0].targetDate" ).value( "2026-11-27" ) )
                .andExpect( jsonPath( "$[0].submittedAt" ).value( "2026-11-27T08:20:00" ) )
                .andExpect( jsonPath( "$[0].totalScore" ).value( 96.8 ) )
                .andExpect( jsonPath( "$[0].scoredAt" ).value( "2026-11-30T08:01:00" ) )
                .andExpect( jsonPath( "$[0].scores[0].item" ).value( "코스피 방향" ) )
                .andExpect( jsonPath( "$[0].kospiChange" ).value( -0.64 ) )
                .andExpect( jsonPath( "$[0].ecosAt" ).value( "2026-11-30T08:00:00" ) )
                .andExpect( jsonPath( "$[0].basis[0].title" ).value( "이슈 4" ) )
                .andExpect( jsonPath( "$[0].basis[0].ranking" ).value( 1 ) )
                .andExpect( jsonPath( "$[0].basis[0].impact" ).value( "원인 언급" ) )
                .andExpect( jsonPath( "$[0].footnotes[0].kind" ).value( "지수" ) )
                .andExpect( jsonPath( "$[0].footnotes[1].sourceKey" ).value( "eqmirae/9001" ) )
                .andExpect( jsonPath( "$[0].footnotes[1].body" ).value( "미 금리 반등에 전기전자 약세 마감" ) )
                .andExpect( jsonPath( "$[0].footnotes[1].confirmed" ).value( true ) )
                .andExpect( jsonPath( "$[0].quality.dropped" ).value( 1 ) )
                .andExpect( jsonPath( "$[0].quality.badNumbers" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].basis[1].position" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].basis[1].fact" ).doesNotExist() )
                .andExpect( jsonPath( "$[0].feedback" ).value( "모두 맞힘" ) )
                .andExpect( jsonPath( "$[0].model" ).value( "gemini-3.5-flash-lite" ) )
                .andExpect( jsonPath( "$[0].feedbackAt" ).value( "2026-11-30T08:41:00" ) );
    }
}
