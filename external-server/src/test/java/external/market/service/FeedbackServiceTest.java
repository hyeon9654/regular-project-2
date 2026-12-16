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

import external.market.model.dto.BasisDto;
import external.market.model.dto.FeedbackDto;
import external.market.model.dto.FootnoteDto;
import external.market.model.dto.JobDto;
import external.market.model.dto.PredictionDto;
import external.market.model.dto.QualityDto;
import external.market.model.entity.BasisEntity;
import external.market.model.entity.EvaluationEntity;
import external.market.model.entity.FootnoteEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.QualityEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.BasisRepository;
import external.market.model.repository.EvaluationRepository;
import external.market.model.repository.FootnoteRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.QualityRepository;
import external.market.model.repository.RunRepository;

/*
    AI 피드백 저장 · 부탁 시험 ( DB , Redis 대신 mock )
    3번 예측 ( 채점 96.8 , 피드백 없음 ) 의 근거 이슈는 4 , 5
    12-15 출처 : 1 지수 , 2 채점 , 3 업종 ( 이슈 4 ) , 4 후속글 ( 이슈 4 , 원문 812 ) , 5 그날이슈 ( 이슈 30 ) , 검사 기록
*/

class FeedbackServiceTest {

    private static final LocalDateTime AT = LocalDateTime.of( 2026 , 11 , 30 , 8 , 40 );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final PredictionRepository predictionRepository = mock( PredictionRepository.class );
    private final BasisRepository basisRepository = mock( BasisRepository.class );
    private final EvaluationRepository evaluationRepository = mock( EvaluationRepository.class );
    private final GeminiService geminiService = mock( GeminiService.class );
    private final MarketJobService marketJobService = mock( MarketJobService.class );
    private final FootnoteRepository footnoteRepository = mock( FootnoteRepository.class );
    private final QualityRepository qualityRepository = mock( QualityRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final IssueRepository issueRepository = mock( IssueRepository.class );
    private final FeedbackService feedbackService = new FeedbackService( runRepository , predictionRepository , basisRepository ,
            evaluationRepository , geminiService , marketJobService , footnoteRepository , qualityRepository , messageRepository , issueRepository );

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
        when( messageRepository.existsById( 812L ) ).thenReturn( true );
        when( issueRepository.existsById( 30L ) ).thenReturn( true );
    }

//  근거 이슈 평가 한 줄
    private BasisDto basis( Long issueId , String fact , String impact ){
        return BasisDto.builder().issueId( issueId ).fact( fact ).impact( impact ).reason( " 이유 " + issueId + " " ).build();
    }

//  출처 한 개
    private FootnoteDto footnote( int no , Long issueId , String kind , Long messageId , String code , String value , String similarity , boolean confirmed ){
        return FootnoteDto.builder().no( no ).issueId( issueId ).kind( kind ).messageId( messageId ).code( code )
                .value( value == null ? null : new BigDecimal( value ) ).similarity( similarity == null ? null : new BigDecimal( similarity ) )
                .confirmed( confirmed ).build();
    }

//  맞는 출처 5개
    private List<FootnoteDto> footnotes(){
        return List.of(
                footnote( 1 , null , "지수" , null , "KOSPI" , "-0.64" , null , false ) ,
                footnote( 2 , null , "채점" , null , "총점" , "96.8" , null , false ) ,
                footnote( 3 , 4L , "업종" , null , "업종:전기전자" , "-1.10" , null , false ) ,
                footnote( 4 , 4L , "후속글" , 812L , null , null , "0.78149" , true ) ,
                footnote( 5 , 30L , "그날이슈" , null , null , null , null , false ) );
    }

//  검사 기록
    private QualityDto quality(){
        return QualityDto.builder().sentences( 4 ).dropped( 1 ).retries( 1 ).badSources( 0 ).badNumbers( 2 ).build();
    }

//  성공 결과 ( 3번 예측 , 평가 목록 , 출처 , 검사 기록 )
    private FeedbackDto success( List<BasisDto> basis , List<FootnoteDto> footnotes , QualityDto quality ){
        PredictionDto predictionDto = PredictionDto.builder().predictionId( 3L ).feedback( " 방향과 범위를 모두 맞혔음 [1,2] " ).basis( basis )
                .footnotes( footnotes ).quality( quality ).build();
        return FeedbackDto.builder().scheduledFor( AT ).status( "성공" ).predictions( List.of( predictionDto ) ).build();
    }

//  성공 결과 ( 출처 , 검사 기록은 맞는 값 )
    private FeedbackDto success( List<BasisDto> basis ){
        return success( basis , footnotes() , quality() );
    }

    @Test
    @DisplayName ("성공 : run 한 줄 ( AI 피드백 ) , 피드백 글 , 근거 이슈마다 평가 ( 모델 이름 함께 )")
    void save(){
        assertTrue( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "후속 글 있음" , "언급 없음" ) ) ) ) );

        ArgumentCaptor<RunEntity> run = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( run.capture() );
        assertEquals( "AI 피드백" , run.getValue().getJob() );
        assertEquals( "성공" , run.getValue().getStatus() );
        assertEquals( AT , run.getValue().getScheduledFor() );

        assertEquals( "방향과 범위를 모두 맞혔음 [1,2]" , prediction.getFeedback() );

    //  12-15 출처 5줄 ( 유사도는 소수 셋째 자리 , 후속글만 AI 확인 ) , 검사 기록 한 줄
        ArgumentCaptor<FootnoteEntity> footnote = ArgumentCaptor.forClass( FootnoteEntity.class );
        verify( footnoteRepository , times( 5 ) ).save( footnote.capture() );
        assertEquals( 3L , footnote.getAllValues().get( 3 ).getPredictionId() );
        assertEquals( 812L , footnote.getAllValues().get( 3 ).getMessageId() );
        assertEquals( new BigDecimal( "0.781" ) , footnote.getAllValues().get( 3 ).getSimilarity() );
        assertTrue( footnote.getAllValues().get( 3 ).getConfirmed() );
        assertFalse( footnote.getAllValues().get( 0 ).getConfirmed() );
        assertEquals( new BigDecimal( "-0.640" ) , footnote.getAllValues().get( 0 ).getValue() );
        ArgumentCaptor<QualityEntity> saved = ArgumentCaptor.forClass( QualityEntity.class );
        verify( qualityRepository ).save( saved.capture() );
        assertEquals( 3L , saved.getValue().getPredictionId() );
        assertEquals( 2 , saved.getValue().getBadNumbers() );

        ArgumentCaptor<EvaluationEntity> evaluation = ArgumentCaptor.forClass( EvaluationEntity.class );
        verify( evaluationRepository , times( 2 ) ).save( evaluation.capture() );
        assertEquals( 4L , evaluation.getAllValues().get( 0 ).getIssueId() );
        assertEquals( "원인 언급" , evaluation.getAllValues().get( 0 ).getImpact() );
        assertEquals( "이유 4" , evaluation.getAllValues().get( 0 ).getReason() );
        assertEquals( "gemini-3.5-flash-lite" , evaluation.getAllValues().get( 1 ).getModel() );
    }

    @Test
    @DisplayName ("근거 이슈가 빠지거나 다르거나 , 판정이 정해진 말이 아니면 아무것도 저장하지 않는다")
    void wrongBasis(){
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 9L , "후속 글 있음" , "언급 없음" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "아마도" , "언급 없음" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "후속 글 있음" , "큼" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , null , "언급 없음" ) ) ) ) );
        assertFalse( feedbackService.save( success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "후속 글 있음" , null ) ) ) ) );
        assertFalse( feedbackService.save( FeedbackDto.builder().scheduledFor( AT ).predictions( List.of() ).build() ) );

        verify( runRepository , never() ).save( any() );
        verify( evaluationRepository , never() ).save( any() );
        assertNull( prediction.getFeedback() );
    }

    @Test
    @DisplayName ("이미 피드백이 있거나 채점 전인 예측 , 빈 피드백 글이면 저장하지 않는다")
    void notWaiting(){
        List<BasisDto> both = List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "후속 글 있음" , "언급 없음" ) );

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
    @DisplayName ("12-15 출처가 틀리거나 검사 기록이 없으면 아무것도 저장하지 않는다 ( 없는 원문 · 이슈 , 근거 아닌 이슈 , 번호 겹침 , 종류 )")
    void wrongFootnotes(){
        List<BasisDto> both = List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "후속 글 없음" , "확인 못 함" ) );
        FootnoteDto index = footnote( 1 , null , "지수" , null , "KOSPI" , "-0.64" , null , false );

    //  없는 원문 , 근거 이슈가 아닌 업종 , 없는 그날이슈 , 번호 겹침 , 정해지지 않은 종류 , 유사도 1 넘음 , 지수에 이슈 번호
        assertFalse( feedbackService.save( success( both , List.of( index , footnote( 2 , 4L , "후속글" , 999L , null , null , "0.8" , true ) ) , quality() ) ) );
        assertFalse( feedbackService.save( success( both , List.of( index , footnote( 2 , 9L , "업종" , null , "업종:금융" , "0.1" , null , false ) ) , quality() ) ) );
        assertFalse( feedbackService.save( success( both , List.of( index , footnote( 2 , 31L , "그날이슈" , null , null , null , null , false ) ) , quality() ) ) );
        assertFalse( feedbackService.save( success( both , List.of( index , footnote( 1 , null , "채점" , null , "총점" , "96.8" , null , false ) ) , quality() ) ) );
        assertFalse( feedbackService.save( success( both , List.of( index , footnote( 2 , null , "뉴스" , null , null , null , null , false ) ) , quality() ) ) );
        assertFalse( feedbackService.save( success( both , List.of( index , footnote( 2 , 4L , "후속글" , 812L , null , null , "1.2" , true ) ) , quality() ) ) );
        assertFalse( feedbackService.save( success( both , List.of( footnote( 1 , 4L , "지수" , null , "KOSPI" , "-0.64" , null , false ) ) , quality() ) ) );

    //  출처 목록이 없거나 , 검사 기록이 없거나 , 검사 기록 칸이 빠지거나 음수
        assertFalse( feedbackService.save( success( both , null , quality() ) ) );
        assertFalse( feedbackService.save( success( both , footnotes() , null ) ) );
        assertFalse( feedbackService.save( success( both , footnotes() , QualityDto.builder().sentences( 3 ).dropped( 0 ).retries( 0 ).badSources( 0 ).build() ) ) );
        assertFalse( feedbackService.save( success( both , footnotes() , QualityDto.builder().sentences( 3 ).dropped( -1 ).retries( 0 ).badSources( 0 ).badNumbers( 0 ).build() ) ) );

        verify( runRepository , never() ).save( any() );
        verify( footnoteRepository , never() ).save( any() );
        verify( qualityRepository , never() ).save( any() );
        assertNull( prediction.getFeedback() );
    }

    @Test
    @DisplayName ("부탁 : 작업 큐 종류 market-feedback 으로 넘긴다")
    void start(){
        when( marketJobService.submit( "market-feedback" , AT ) ).thenReturn( true , false );
        assertTrue( feedbackService.start( AT ) );
        assertFalse( feedbackService.start( AT ) );
        verify( runRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("작업 큐 결과 : 미리 받은 번호로 run 한 줄 , 같은 결과가 두 번 와도 평가는 한 번만")
    void applyResult(){
        JobDto jobDto = JobDto.builder().runId( 41L ).scheduledFor( AT ).build();
        when( marketJobService.insertRun( 41L , "AI 피드백" , AT , "성공" ) ).thenReturn( true , false );
        FeedbackDto result = success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) , basis( 5L , "후속 글 있음" , "언급 없음" ) ) );

        feedbackService.applyResult( jobDto , result );
        feedbackService.applyResult( jobDto , result );

        verify( evaluationRepository , times( 2 ) ).save( any() );
        verify( runRepository , never() ).save( any() );
    }

    @Test
    @DisplayName ("작업 큐 결과가 없거나 ( 3번 다 실패 ) , 회차 시각이 다르거나 , 모양이 틀리면 그 번호로 실패를 남긴다")
    void applyFailed(){
        JobDto jobDto = JobDto.builder().runId( 41L ).scheduledFor( AT ).build();
        when( marketJobService.insertRun( 41L , "AI 피드백" , AT , "실패" ) ).thenReturn( true );

        feedbackService.applyResult( jobDto , null );
        feedbackService.applyResult( jobDto , FeedbackDto.builder().scheduledFor( AT.plusDays( 1 ) ).status( "자료 없음" ).build() );
        feedbackService.applyResult( jobDto , success( List.of( basis( 4L , "후속 글 있음" , "원인 언급" ) ) ) );

        verify( marketJobService , times( 3 ) ).insertRun( 41L , "AI 피드백" , AT , "실패" );
        verify( evaluationRepository , never() ).save( any() );
        assertNull( prediction.getFeedback() );
    }
}
