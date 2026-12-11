package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import external.market.model.dto.BasisDto;
import external.market.model.dto.FeedbackDto;
import external.market.model.dto.PredictionDto;
import external.market.model.entity.BasisEntity;
import external.market.model.entity.EvaluationEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.BasisRepository;
import external.market.model.repository.EvaluationRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.RunRepository;

/*
    AI 피드백 저장 · 부탁 시험 ( DB 대신 mock )
    3번 예측 ( 채점 96.8 , 피드백 없음 ) 의 근거 이슈는 4 , 5
*/

class FeedbackServiceTest {

    private static final LocalDateTime AT = LocalDateTime.of( 2026 , 11 , 30 , 8 , 40 );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final PredictionRepository predictionRepository = mock( PredictionRepository.class );
    private final BasisRepository basisRepository = mock( BasisRepository.class );
    private final EvaluationRepository evaluationRepository = mock( EvaluationRepository.class );
    private final GeminiService geminiService = mock( GeminiService.class );
    private final FeedbackService feedbackService = new FeedbackService( runRepository , predictionRepository , basisRepository ,
            evaluationRepository , geminiService , RestClient.create() );

    private PredictionEntity prediction;

    @BeforeEach
    void setUp(){
        prediction = PredictionEntity.builder().predictionId( 3L ).userId( 1L ).targetDate( LocalDate.of( 2026 , 11 , 27 ) )
                .reason( "미 금리 반등" ).totalScore( new BigDecimal( "96.8" ) ).build();
        when( predictionRepository.findById( 3L ) ).thenReturn( Optional.of( prediction ) );
        when( basisRepository.findByPredictionIdOrderByPositionAsc( 3L ) ).thenReturn( List.of(
                BasisEntity.builder().predictionId( 3L ).issueId( 4L ).position( 1 ).build() ,
                BasisEntity.builder().predictionId( 3L ).issueId( 5L ).position( 2 ).build() ) );
        when( geminiService.getModel() ).thenReturn( "gemini-3.5-flash-lite" );
    }

//  근거 이슈 평가 한 줄
    private BasisDto basis( Long issueId , String fact , String impact ){
        return BasisDto.builder().issueId( issueId ).fact( fact ).impact( impact ).reason( " 이유 " + issueId + " " ).build();
    }

//  성공 결과 ( 3번 예측 , 평가 목록 )
    private FeedbackDto success( List<BasisDto> basis ){
        PredictionDto predictionDto = PredictionDto.builder().predictionId( 3L ).feedback( " 방향과 범위를 모두 맞혔음 " ).basis( basis ).build();
        return FeedbackDto.builder().scheduledFor( AT ).status( "성공" ).predictions( List.of( predictionDto ) ).build();
    }

    @Test
    @DisplayName ("성공 : run 한 줄 ( AI 피드백 ) , 피드백 글 , 근거 이슈마다 평가 ( 모델 이름 함께 )")
    void save(){
        assertTrue( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) , basis( 5L , "일어남" , "일부" ) ) ) ) );

        ArgumentCaptor<RunEntity> run = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( run.capture() );
        assertEquals( "AI 피드백" , run.getValue().getJob() );
        assertEquals( "성공" , run.getValue().getStatus() );
        assertEquals( AT , run.getValue().getScheduledFor() );

        assertEquals( "방향과 범위를 모두 맞혔음" , prediction.getFeedback() );

        ArgumentCaptor<EvaluationEntity> evaluation = ArgumentCaptor.forClass( EvaluationEntity.class );
        verify( evaluationRepository , times( 2 ) ).save( evaluation.capture() );
        assertEquals( 4L , evaluation.getAllValues().get( 0 ).getIssueId() );
        assertEquals( "주원인" , evaluation.getAllValues().get( 0 ).getImpact() );
        assertEquals( "이유 4" , evaluation.getAllValues().get( 0 ).getReason() );
        assertEquals( "gemini-3.5-flash-lite" , evaluation.getAllValues().get( 1 ).getModel() );
    }

    @Test
    @DisplayName ("근거 이슈가 빠지거나 다르거나 , 판정이 정해진 말이 아니면 아무것도 저장하지 않는다")
    void wrongBasis(){
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) , basis( 9L , "일어남" , "일부" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) , basis( 5L , "아마도" , "일부" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) , basis( 5L , "일어남" , "큼" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) , basis( 5L , null , "일부" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "일어남" , "주원인" ) , basis( 5L , "일어남" , null ) ) ) ) );
        assertFalse( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).predictions( List.of() ).build() ) );

        verify( runRepository , never() ).save( any() );
        verify( evaluationRepository , never() ).save( any() );
        assertNull( prediction.getFeedback() );
    }

    @Test
    @DisplayName ("이미 피드백이 있거나 채점 전인 예측 , 빈 피드백 글이면 저장하지 않는다")
    void notWaiting(){
        List<BasisDto> both = List.of( basis( 4L , "일어남" , "주원인" ) , basis( 5L , "일어남" , "일부" ) );

        prediction.setFeedback( "먼저 쓴 피드백" );
        assertFalse( feedbackService.save( success( both ) ) );

        prediction.setFeedback( null );
        prediction.setTotalScore( null );
        assertFalse( feedbackService.save( success( both ) ) );

        prediction.setTotalScore( new BigDecimal( "96.8" ) );
        PredictionDto empty = PredictionDto.builder().predictionId( 3L ).feedback( " " ).basis( both ).build();
        assertFalse( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).status( "성공" ).predictions( List.of( empty ) ).build() ) );

        verify( runRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("자료 없음 · 실패는 예측 없이 run 한 줄 , 성공인데 예측이 없으면 false")
    void noData(){
        assertTrue( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).status( "자료 없음" ).build() ) );
        assertTrue( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).status( "실패" ).predictions( new ArrayList<>() ).build() ) );
        assertFalse( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).status( "성공" ).predictions( new ArrayList<>() ).build() ) );
        assertFalse( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).status( "끝" ).build() ) );
        verify( runRepository , times( 2 ) ).save( any() );
    }

    @Test
    @DisplayName ("부탁 : 서버3 설정이 없으면 하지 않고 , 서버3 이 꺼져 있으면 실패 회차를 남긴다")
    void start(){
    //  1. 설정 없음
        assertFalse( feedbackService.start( AT ) );
        verify( runRepository , never() ).save( any() );

    //  2. 아무도 듣지 않는 주소 ( 1번 포트 ) ==>> 연결 실패
        ReflectionTestUtils.setField( feedbackService , "server3Url" , "http://127.0.0.1:1" );
        ReflectionTestUtils.setField( feedbackService , "server3Token" , "test-token" );
        assertFalse( feedbackService.start( AT ) );
        ArgumentCaptor<RunEntity> run = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( run.capture() );
        assertEquals( "AI 피드백" , run.getValue().getJob() );
        assertEquals( "실패" , run.getValue().getStatus() );
    }
}
