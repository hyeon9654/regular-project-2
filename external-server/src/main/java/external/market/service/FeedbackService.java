package external.market.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.BasisDto;
import external.market.model.dto.FeedbackDto;
import external.market.model.dto.FootnoteDto;
import external.market.model.dto.JobDto;
import external.market.model.dto.PredictionDto;
import external.market.model.dto.QualityDto;
import external.market.model.entity.BasisEntity;
import external.market.model.entity.EvaluationEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.BasisRepository;
import external.market.model.repository.EvaluationRepository;
import external.market.model.repository.FootnoteRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.QualityRepository;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;

/*
    AI 피드백 ( 채점이 끝난 예측을 서버3 시황이 Gemini 로 실제 결과와 견줘 본다 , 12-14 HTTP 에서 Redis 로 옮김 )

    [1] 언제 : 거래일 8시 40분 ( 8시 ECOS 수집 · 채점 뒤 ) , 늦게 채점된 예측은 30분마다 다시 확인할 때 ( 17시 30분까지 )
    [2] 흐름은 이슈 묶기와 같다
        서버1 이 서버3 담당자 작업 큐 ( 종류 market-feedback , 번호 active ) 에 { runId , scheduledFor , submittedAt } 을 넣는다
        ==>> 서버3 일꾼이 Redis 요청 feedback-targets 로 기다리는 예측을 받아 Gemini 에 묻고 ( 서버1 이 대신 부름 ) , 결과를 작업 큐 결과 칸에 쓴다
        ==>> MarketJobResults 가 1초마다 읽어 applyResult( ) 로 저장한다
    [3] 결과 저장 : run 1줄 ( 작업 AI 피드백 ) , 예측마다 피드백 글 ( prediction.feedback ) , 근거 이슈마다 평가 ( evaluation )
        근거 이슈 평가는 그 예측의 근거 이슈 모두에 한 줄씩 있어야 한다 ( 빠지거나 다른 이슈가 있으면 저장하지 않고 실패로 남긴다 )
    [4] 12-15 출처 : 피드백 글 속 출처 번호마다 footnote 한 줄 , 예측마다 검사 기록 quality 한 줄 ( 설계 feedback-sources.md )
        판정 말도 바꿨다 : fact 후속 글 있음 / 없음 , impact 원인 언급 / 언급 없음 / 확인 못 함
        없는 원문 · 이슈를 가리키는 출처는 저장 전에 거른다 ( 외래 키 오류로 저장이 1초마다 되풀이되지 않게 )
*/

@Service
@RequiredArgsConstructor
public class FeedbackService {

//  작업 이름 ( run.job ) , 작업 큐 종류 ( 서버3 job_worker.py 와 같아야 한다 )
    public static final String JOB = "AI 피드백";
    public static final String KIND = "market-feedback";

//  서버3 이 보낼 수 있는 결과 , 근거 이슈 판정 , 출처 종류
    private static final List<String> STATUSES = List.of( "성공" , "자료 없음" , "실패" );
    public static final List<String> FACTS = List.of( "후속 글 있음" , "후속 글 없음" );
    public static final List<String> IMPACTS = List.of( "원인 언급" , "언급 없음" , "확인 못 함" );
    public static final List<String> KINDS = List.of( "지수" , "채점" , "업종" , "후속글" , "그날이슈" );

    private final RunRepository runRepository;
    private final PredictionRepository predictionRepository;
    private final BasisRepository basisRepository;
    private final EvaluationRepository evaluationRepository;
    private final GeminiService geminiService;
    private final MarketJobService marketJobService;
    private final FootnoteRepository footnoteRepository;
    private final QualityRepository qualityRepository;
    private final MessageRepository messageRepository;
    private final IssueRepository issueRepository;


//  [1] 작업 큐 결과 저장 ( MarketJobResults 가 부른다 )
//      결과가 없거나 ( 서버3 이 3번 다 실패 , 1시간 넘게 안 끝남 ) , 회차 시각이 다르거나 , 모양이 틀리면 그 회차를 실패로 남긴다
//  @Transactional : 회차 , 피드백 글 , 근거 이슈 평가가 모두 들어가거나 , 하나라도 실패하면 모두 되돌린다
    @Transactional
    public void applyResult( JobDto jobDto , FeedbackDto feedbackDto ){
        if( feedbackDto != null && jobDto.getScheduledFor().equals( feedbackDto.getScheduledFor() ) && save( feedbackDto , jobDto.getRunId() ) ){ return; }
        save( FeedbackDto.builder().scheduledFor( jobDto.getScheduledFor() ).status( "실패" ).build() , jobDto.getRunId() );
    }

//  결과 저장 ( 저장했으면 true , 결과 모양이 틀리면 false , 시험에서도 부른다 )
    @Transactional
    public boolean save( FeedbackDto feedbackDto ){
        return save( feedbackDto , null );
    }

//  runId : 미리 받아 둔 run 번호 ( null 이면 새 번호 )
    private boolean save( FeedbackDto feedbackDto , Long runId ){

    //  1. 회차 시각과 결과가 있어야 한다
        if( feedbackDto == null || feedbackDto.getScheduledFor() == null ){ return false; }
        if( feedbackDto.getStatus() == null || STATUSES.contains( feedbackDto.getStatus() ) == false ){ return false; }
        List<PredictionDto> predictionDtos = feedbackDto.getPredictions();
        if( predictionDtos == null ){ predictionDtos = new ArrayList<>(); }

    //  2. 성공이면 예측이 있어야 하고 , 자료 없음 · 실패면 예측이 없어야 한다
        boolean success = feedbackDto.getStatus().equals( "성공" );
        if( success != ( predictionDtos.size() > 0 ) ){ return false; }

    //  3. 예측마다 확인 ( 저장하기 전에 모두 확인한다 )
        List<PredictionEntity> predictionEntities = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for( PredictionDto predictionDto : predictionDtos ){
            PredictionEntity predictionEntity = check( predictionDto );
            if( predictionEntity == null || seen.add( predictionEntity.getPredictionId() ) == false ){ return false; }
            predictionEntities.add( predictionEntity );
        }

    //  4. 회차 한 줄 저장 ( 미리 받아 둔 번호가 있으면 그 번호로 , 이미 있으면 저장이 끝난 결과라 그대로 끝 )
        if( runId == null ){
            runRepository.save( RunEntity.builder()
                    .job( JOB )
                    .scheduledFor( feedbackDto.getScheduledFor() )
                    .status( feedbackDto.getStatus() )
                    .build() );
        }else if( marketJobService.insertRun( runId , JOB , feedbackDto.getScheduledFor() , feedbackDto.getStatus() ) == false ){
            return true;
        }

    //  5. 피드백 글 , 근거 이슈 평가 저장 ( 어느 모델이 썼는지 함께 남긴다 )
        for( int i = 0 ; i < predictionDtos.size() ; i++ ){
            PredictionDto predictionDto = predictionDtos.get( i );
            PredictionEntity predictionEntity = predictionEntities.get( i );
            predictionEntity.setFeedback( predictionDto.getFeedback().trim() );
            for( BasisDto basisDto : predictionDto.getBasis() ){
                evaluationRepository.save( EvaluationEntity.builder()
                        .predictionId( predictionEntity.getPredictionId() )
                        .issueId( basisDto.getIssueId() )
                        .fact( basisDto.getFact() )
                        .impact( basisDto.getImpact() )
                        .reason( basisDto.getReason().trim() )
                        .model( geminiService.getModel() )
                        .build() );
            }
        //  6. 출처 , 검사 기록 ( 12-15 )
            for( FootnoteDto footnoteDto : predictionDto.getFootnotes() ){
                footnoteRepository.save( footnoteDto.toEntity( predictionEntity.getPredictionId() ) );
            }
            qualityRepository.save( predictionDto.getQuality().toEntity( predictionEntity.getPredictionId() ) );
        }
        return true;
    }


//  [2] 서버3 에 피드백 부탁 ( 부탁했으면 true , 설정이 없거나 앞 회차가 아직 안 끝났으면 false )
    public boolean start( LocalDateTime scheduledFor ){
        return marketJobService.submit( KIND , scheduledFor );
    }


//  예측 하나 확인 ( 맞으면 예측 엔티티 , 틀리면 null )
    private PredictionEntity check( PredictionDto predictionDto ){

    //  1. 채점은 끝났고 아직 피드백이 없는 예측이어야 한다 ( 같은 예측에 두 번 쓰지 않는다 )
        if( predictionDto == null || predictionDto.getPredictionId() == null ){ return null; }
        Optional<PredictionEntity> optional = predictionRepository.findById( predictionDto.getPredictionId() );
        if( optional.isEmpty() ){ return null; }
        PredictionEntity predictionEntity = optional.get();
        if( predictionEntity.getTotalScore() == null || predictionEntity.getFeedback() != null ){ return null; }

    //  2. 피드백 글
        if( predictionDto.getFeedback() == null || predictionDto.getFeedback().isBlank() ){ return null; }

    //  3. 근거 이슈 평가 : 그 예측의 근거 이슈마다 한 줄씩 , 판정은 정해진 말만
        List<BasisDto> basisDtos = predictionDto.getBasis();
        if( basisDtos == null ){ return null; }
        Set<Long> basisIds = new HashSet<>();
        for( BasisEntity basisEntity : basisRepository.findByPredictionIdOrderByPositionAsc( predictionEntity.getPredictionId() ) ){
            basisIds.add( basisEntity.getIssueId() );
        }
        Set<Long> sentIds = new HashSet<>();
        for( BasisDto basisDto : basisDtos ){
            if( basisDto == null || basisDto.getIssueId() == null ){ return null; }
            if( basisDto.getFact() == null || basisDto.getImpact() == null ){ return null; }
            if( FACTS.contains( basisDto.getFact() ) == false || IMPACTS.contains( basisDto.getImpact() ) == false ){ return null; }
            if( basisDto.getReason() == null || basisDto.getReason().isBlank() ){ return null; }
            sentIds.add( basisDto.getIssueId() );
        }
        if( sentIds.size() != basisDtos.size() || sentIds.equals( basisIds ) == false ){ return null; }

    //  4. 출처와 검사 기록 ( 12-15 )
        if( checkFootnotes( predictionDto.getFootnotes() , basisIds ) == false ){ return null; }
        if( checkQuality( predictionDto.getQuality() ) == false ){ return null; }
        return predictionEntity;
    }


//  출처 확인 ( 번호는 1 부터 겹치지 않게 , 종류는 정해진 말만 , 업종 · 후속글은 근거 이슈 , 후속글은 있는 원문 , 그날이슈는 있는 이슈 )
    private boolean checkFootnotes( List<FootnoteDto> footnoteDtos , Set<Long> basisIds ){
        if( footnoteDtos == null ){ return false; }
        Set<Integer> numbers = new HashSet<>();
        for( FootnoteDto footnoteDto : footnoteDtos ){
            if( footnoteDto == null || footnoteDto.getNo() == null || footnoteDto.getNo() < 1 ){ return false; }
            if( numbers.add( footnoteDto.getNo() ) == false ){ return false; }
            String kind = footnoteDto.getKind();
            if( kind == null || KINDS.contains( kind ) == false ){ return false; }
            if( footnoteDto.getCode() != null && footnoteDto.getCode().length() > 30 ){ return false; }
        //  유사도는 0 ~ 1
            if( footnoteDto.getSimilarity() != null
                    && ( footnoteDto.getSimilarity().signum() < 0 || footnoteDto.getSimilarity().compareTo( BigDecimal.ONE ) > 0 ) ){ return false; }
            if( ( kind.equals( "업종" ) || kind.equals( "후속글" ) ) && basisIds.contains( footnoteDto.getIssueId() ) == false ){ return false; }
            if( kind.equals( "후속글" ) ){
                if( footnoteDto.getMessageId() == null || messageRepository.existsById( footnoteDto.getMessageId() ) == false ){ return false; }
            }else if( footnoteDto.getMessageId() != null ){ return false; }
            if( kind.equals( "그날이슈" ) ){
                if( footnoteDto.getIssueId() == null || issueRepository.existsById( footnoteDto.getIssueId() ) == false ){ return false; }
            }
            if( ( kind.equals( "지수" ) || kind.equals( "채점" ) ) && footnoteDto.getIssueId() != null ){ return false; }
        }
        return true;
    }


//  검사 기록 확인 ( 칸이 모두 있고 0 이상 )
    private boolean checkQuality( QualityDto qualityDto ){
        if( qualityDto == null ){ return false; }
        Integer[] values = { qualityDto.getSentences() , qualityDto.getDropped() , qualityDto.getRetries() , qualityDto.getBadSources() , qualityDto.getBadNumbers() };
        for( Integer value : values ){
            if( value == null || value < 0 ){ return false; }
        }
        return true;
    }
}
