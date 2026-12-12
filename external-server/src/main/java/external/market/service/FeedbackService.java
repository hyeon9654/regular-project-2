package external.market.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import external.market.InternalToken;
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

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    AI 피드백 ( 채점이 끝난 예측을 서버3 시황이 Gemini 로 실제 결과와 견줘 본다 )

    [1] 언제 : 거래일 8시 40분 ( 8시 ECOS 수집 · 채점 뒤 ) , 늦게 채점된 예측은 30분마다 다시 확인할 때 ( 17시 30분까지 )
    [2] 흐름은 이슈 묶기와 같다
        서버1 이 서버3 POST /market/jobs/feedback 에 시작을 부탁 ==>> 서버3 은 바로 true 를 돌려주고 뒤에서
        서버1 GET /internal/market/feedback 으로 기다리는 예측을 가져가 Gemini 에 묻고 ==>> POST /internal/market/feedback 으로 결과를 보낸다
    [3] 결과 저장 : run 1줄 ( 작업 AI 피드백 ) , 예측마다 피드백 글 ( prediction.feedback ) , 근거 이슈마다 평가 ( evaluation )
        근거 이슈 평가는 그 예측의 근거 이슈 모두에 한 줄씩 있어야 한다 ( 빠지거나 다른 이슈가 있으면 저장하지 않는다 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackService {

//  작업 이름 ( run.job )
    public static final String JOB = "AI 피드백";

//  서버3 이 보낼 수 있는 결과 , 근거 이슈 판정
    private static final List<String> STATUSES = List.of( "성공" , "자료 없음" , "실패" );
    public static final List<String> FACTS = List.of( "일어남" , "안 일어남" , "알 수 없음" );
    public static final List<String> IMPACTS = List.of( "주원인" , "일부" , "무관" );

    private final RunRepository runRepository;
    private final PredictionRepository predictionRepository;
    private final BasisRepository basisRepository;
    private final EvaluationRepository evaluationRepository;
    private final GeminiService geminiService;
    private final RestClient marketClient;              // MarketConfig 의 marketClient ( 서버3 은 바로 답하므로 20초면 넉넉하다 )

//  서버3 시황 주소 , 토큰 ( IssueService 와 같은 설정 )
    @Value ("${market.server3.url:}")
    private String server3Url;

    @Value ("${market.server3.token:}")
    private String server3Token;


//  [1] 결과 저장 ( 저장했으면 true , 결과 모양이 틀리면 false )
//  @Transactional : 회차 , 피드백 글 , 근거 이슈 평가가 모두 들어가거나 , 하나라도 실패하면 모두 되돌린다
    @Transactional
    public boolean save( FeedbackDto feedbackDto ){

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

    //  4. 회차 한 줄 저장
        runRepository.save( RunEntity.builder()
                .job( JOB )
                .scheduledFor( feedbackDto.getScheduledFor() )
                .status( feedbackDto.getStatus() )
                .build() );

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
        }
        return true;
    }


//  [2] 서버3 에 피드백 시작 부탁 ( 시작했으면 true , 연결 설정이 없거나 이미 하는 중이거나 부탁을 못 했으면 false )
    public boolean start( LocalDateTime scheduledFor ){

    //  1. 서버3 연결 설정이 없으면 못 한다
        boolean hasUrl = server3Url != null && server3Url.isBlank() == false;
        boolean hasToken = server3Token != null && server3Token.isBlank() == false;
        if( hasUrl == false || hasToken == false ){ return false; }

    //  2. 부탁하기 ( 보내는 값 { scheduledFor } , 서버3 답 true : 시작함 , false : 이미 하는 중 )
        try{
            Boolean started = marketClient.post()
                    .uri( server3Url + "/market/jobs/feedback" )
                    .header( InternalToken.HEADER , server3Token )
                    .contentType( MediaType.APPLICATION_JSON )
                    .body( Map.of( "scheduledFor" , scheduledFor ) )
                    .retrieve()
                    .body( Boolean.class );
            return Boolean.TRUE.equals( started );
        }catch( RestClientException e ){
        //  3. 서버3 이 꺼져 있거나 토큰이 틀림 ==>> 이 회차를 실패로 남긴다
            log.warn( "서버3 AI 피드백 부탁 실패 {}" , e.getClass().getSimpleName() );
            runRepository.save( RunEntity.builder()
                    .job( JOB )
                    .scheduledFor( scheduledFor )
                    .status( "실패" )
                    .build() );
            return false;
        }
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
        return predictionEntity;
    }
}
