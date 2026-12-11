package external.market.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.common.log.LoginPerson;
import external.market.model.dto.BasisDto;
import external.market.model.dto.IndicatorDto;
import external.market.model.dto.IssueDto;
import external.market.model.dto.PredictionDto;
import external.market.model.dto.ScoreDto;
import external.market.model.entity.AnalystEntity;
import external.market.model.entity.BasisEntity;
import external.market.model.entity.EvaluationEntity;
import external.market.model.entity.IndicatorEntity;
import external.market.model.entity.IssueEntity;
import external.market.model.entity.PredictionEntity;
import external.market.model.entity.RunEntity;
import external.market.model.entity.ScoreEntity;
import external.market.model.repository.AnalystRepository;
import external.market.model.repository.BasisRepository;
import external.market.model.repository.EvaluationRepository;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.PredictionRepository;
import external.market.model.repository.RunRepository;
import external.market.model.repository.ScoreRepository;

import lombok.RequiredArgsConstructor;

/*
    예측 ( T3 · T8 예측 작성 , T1 · T7 내 예측과 최근 점수 , T5 채점 · AI 피드백 )

    [1] 누구 : 로그인 토큰의 직원 번호 ==>> 직원 표의 사번 ==>> 시황 사용자 ( analyst ) , 초대되지 않은 직원은 쓸 수 없다
    [2] 어느 날 : 오늘이 거래일이고 9시 전이면 오늘 , 아니면 다음 거래일 ( 대상일 9시에 잠긴다 )
    [3] 제출 : 대상일 9시 전까지는 다시 제출해서 고칠 수 있다 ( 한 사람 하루 한 줄 , 근거 이슈는 지우고 새로 넣는다 )
        임시 저장은 브라우저에만 두고 DB 에는 제출한 예측만 둔다
    [4] 최근 예측 : 대상일이 늦은 것부터 5개 , 채점 4줄과 실제 등락률 , AI 피드백과 근거 이슈 평가를 함께 준다
    [5] AI 피드백을 기다리는 예측 : 채점은 끝났고 피드백이 없는 예측 + 그날 장 마감 뒤 이슈와 업종 등락률 ( 서버3 시황이 가져간다 )
*/

@Service
@RequiredArgsConstructor
public class PredictionService {

//  고를 수 있는 방향 , 잠기는 시각 , 근거 이슈 수 , 범위 한계 ( 하루 가격 제한폭 30% ) , 근거 글 길이
    public static final List<String> DIRECTIONS = List.of( "상승" , "보합" , "하락" );
    public static final LocalTime LOCK = LocalTime.of( 9 , 0 );
    private static final int BASIS_MAX = 5;
    private static final BigDecimal LIMIT = new BigDecimal( "30" );
    private static final int REASON_MAX = 2000;

//  AI 피드백에 함께 보낼 그날 이슈 수
    private static final int DAY_ISSUE_MAX = 10;

    private final AnalystRepository analystRepository;
    private final PredictionRepository predictionRepository;
    private final BasisRepository basisRepository;
    private final ScoreRepository scoreRepository;
    private final EvaluationRepository evaluationRepository;
    private final IssueRepository issueRepository;
    private final IndicatorRepository indicatorRepository;
    private final RunRepository runRepository;
    private final TradeDayService tradeDayService;
    private final ScoreService scoreService;


//  [1] 로그인한 직원의 시황 사용자 번호 ( 직원 로그인이 아니거나 초대되지 않았으면 null )
    public Long findUserId(){
        Long employeeId = LoginPerson.findNow().employeeId();
        if( employeeId == null ){ return null; }
        Optional<AnalystEntity> optional = analystRepository.findByEmployeeId( employeeId );
        if( optional.isEmpty() ){ return null; }
        return optional.get().getUserId();
    }


//  [2] 지금 쓰는 예측의 대상일 ( 오늘이 거래일이고 9시 전이면 오늘 , 아니면 다음 거래일 )
    public LocalDate findTargetDate(){
        LocalDateTime now = tradeDayService.nowMinute();
        LocalDate today = now.toLocalDate();
        if( tradeDayService.isTradeDay( today ) && now.toLocalTime().isBefore( LOCK ) ){ return today; }
        return tradeDayService.nextTradeDay( today );
    }


//  [3] 지금 쓰는 예측 ( T3 · T8 , 아직 제출하지 않았으면 대상일과 잠기는 시각만 )
    public PredictionDto findNow( Long userId ){
        LocalDate targetDate = findTargetDate();
        Optional<PredictionEntity> optional = predictionRepository.findByUserIdAndTargetDate( userId , targetDate );
        if( optional.isPresent() ){ return toDto( optional.get() ); }
        return PredictionDto.builder()
                .targetDate( targetDate )
                .lockAt( targetDate.atTime( LOCK ) )
                .basis( new ArrayList<>() )
                .scores( new ArrayList<>() )
                .build();
    }


//  [4] 제출 ( 저장했으면 true , 대상일이 지금 쓰는 날이 아니거나 값이 틀리면 false )
//  @Transactional : 예측 한 줄과 근거 이슈들이 함께 들어가거나 함께 되돌려진다
    @Transactional
    public boolean submit( Long userId , PredictionDto predictionDto ){

    //  1. 대상일 : 지금 쓰는 날만 ( 9시가 지나면 대상일이 다음 거래일로 바뀌어서 잠긴 예측은 고칠 수 없다 )
        if( predictionDto == null || predictionDto.getTargetDate() == null ){ return false; }
        if( predictionDto.getTargetDate().equals( findTargetDate() ) == false ){ return false; }

    //  2. 방향 , 범위 , 근거 글
        if( checkIndex( predictionDto.getKospiDir() , predictionDto.getKospiLo() , predictionDto.getKospiHi() ) == false ){ return false; }
        if( checkIndex( predictionDto.getKosdaqDir() , predictionDto.getKosdaqLo() , predictionDto.getKosdaqHi() ) == false ){ return false; }
        String reason = predictionDto.getReason();
        if( reason == null || reason.isBlank() || reason.trim().length() > REASON_MAX ){ return false; }

    //  3. 근거 이슈 : 1 ~ 5개 , 겹치지 않고 , DB 에 있는 이슈만
        List<Long> issueIds = predictionDto.getIssueIds();
        if( issueIds == null || issueIds.isEmpty() || issueIds.size() > BASIS_MAX ){ return false; }
        if( issueIds.contains( null ) || new HashSet<>( issueIds ).size() != issueIds.size() ){ return false; }
        if( issueRepository.findAllById( issueIds ).size() != issueIds.size() ){ return false; }

    //  4. 저장 ( 처음이면 새 줄 , 이미 있으면 값을 고치고 근거 이슈를 지운 뒤 새로 넣는다 )
        Optional<PredictionEntity> optional = predictionRepository.findByUserIdAndTargetDate( userId , predictionDto.getTargetDate() );
        Long predictionId;
        if( optional.isPresent() ){
            PredictionEntity predictionEntity = optional.get();
            predictionDto.copyTo( predictionEntity );
            predictionId = predictionEntity.getPredictionId();
            basisRepository.deleteByPredictionId( predictionId );
        //  flush : 지우는 SQL 을 지금 바로 보낸다 ( 안 보내면 같은 키로 새로 넣는 SQL 이 먼저 나가 겹칠 수 있다 )
            basisRepository.flush();
        }else{
            predictionId = predictionRepository.save( predictionDto.toEntity( userId ) ).getPredictionId();
        }

    //  5. 근거 이슈 순서대로 ( 1번이 핵심 )
        for( int i = 0 ; i < issueIds.size() ; i++ ){
            basisRepository.save( BasisEntity.builder()
                    .predictionId( predictionId )
                    .issueId( issueIds.get( i ) )
                    .position( i + 1 )
                    .build() );
        }
        return true;
    }


//  [5] 최근 예측 5개 ( 대상일이 늦은 것부터 , 채점 · AI 피드백 포함 )
    public List<PredictionDto> findRecent( Long userId ){
        List<PredictionDto> predictionDtos = new ArrayList<>();
        for( PredictionEntity predictionEntity : predictionRepository.findTop5ByUserIdOrderByTargetDateDesc( userId ) ){
            predictionDtos.add( toDto( predictionEntity ) );
        }
        return predictionDtos;
    }


//  [6] AI 피드백을 기다리는 예측 ( 서버3 시황이 가져간다 , 대상일이 이른 것부터 )
    public List<PredictionDto> findPending(){
        List<PredictionDto> predictionDtos = new ArrayList<>();
        for( PredictionEntity predictionEntity : predictionRepository.findByTotalScoreIsNotNullAndFeedbackIsNullOrderByTargetDateAsc() ){
            LocalDate day = predictionEntity.getTargetDate();
            predictionDtos.add( toDto( predictionEntity ).toBuilder()
                    .dayIssues( findDayIssues( day ) )
                    .sectors( findSectors( day ) )
                    .build() );
        }
        return predictionDtos;
    }


//  [7] AI 피드백을 기다리는 예측이 있는지 ( 30분마다 다시 확인할 때 )
    public boolean hasPending(){
        return predictionRepository.findByTotalScoreIsNotNullAndFeedbackIsNullOrderByTargetDateAsc().isEmpty() == false;
    }


//  엔티티 ==>> DTO ( 근거 이슈와 평가 , 채점 , 실제 등락률을 함께 )
    public PredictionDto toDto( PredictionEntity predictionEntity ){

        Long predictionId = predictionEntity.getPredictionId();

    //  1. 근거 이슈 평가 ( 이슈 번호 : 평가 )
        Map<Long,EvaluationEntity> evaluations = new HashMap<>();
        for( EvaluationEntity evaluationEntity : evaluationRepository.findByPredictionId( predictionId ) ){
            evaluations.put( evaluationEntity.getIssueId() , evaluationEntity );
        }

    //  2. 근거 이슈 ( 순서대로 , 이슈 제목 · 요약 · 순위 , 평가가 있으면 함께 )
        List<BasisDto> basisDtos = new ArrayList<>();
        for( BasisEntity basisEntity : basisRepository.findByPredictionIdOrderByPositionAsc( predictionId ) ){
            BasisDto.BasisDtoBuilder builder = BasisDto.builder()
                    .position( basisEntity.getPosition() )
                    .issueId( basisEntity.getIssueId() );
            Optional<IssueEntity> issue = issueRepository.findById( basisEntity.getIssueId() );
            if( issue.isPresent() ){
                builder.title( issue.get().getTitle() ).summary( issue.get().getSummary() ).ranking( issue.get().getRanking() );
            }
            EvaluationEntity evaluationEntity = evaluations.get( basisEntity.getIssueId() );
            if( evaluationEntity != null ){
                builder.fact( evaluationEntity.getFact() ).impact( evaluationEntity.getImpact() ).reason( evaluationEntity.getReason() );
            }
            basisDtos.add( builder.build() );
        }

    //  3. 채점 4줄 ( 채점 전이면 비어 있음 )
        List<ScoreDto> scoreDtos = new ArrayList<>();
        LocalDateTime scoredAt = null;
        for( ScoreEntity scoreEntity : scoreRepository.findByPredictionIdOrderByScoreIdAsc( predictionId ) ){
            scoreDtos.add( ScoreDto.from( scoreEntity ) );
            scoredAt = scoreEntity.getCreatedAt();
        }

    //  4. DTO 만들기 ( 실제 등락률 · ECOS 시각은 채점한 뒤에만 , 피드백 모델 · 시각은 평가 줄에서 )
        boolean scored = predictionEntity.getTotalScore() != null;
        EvaluationEntity first = evaluations.isEmpty() ? null : evaluations.values().iterator().next();
        LocalDate day = predictionEntity.getTargetDate();
        return PredictionDto.builder()
                .predictionId( predictionId )
                .targetDate( day )
                .lockAt( day.atTime( LOCK ) )
                .kospiDir( predictionEntity.getKospiDir() )
                .kospiLo( predictionEntity.getKospiLo() )
                .kospiHi( predictionEntity.getKospiHi() )
                .kosdaqDir( predictionEntity.getKosdaqDir() )
                .kosdaqLo( predictionEntity.getKosdaqLo() )
                .kosdaqHi( predictionEntity.getKosdaqHi() )
                .reason( predictionEntity.getReason() )
                .basis( basisDtos )
                .submittedAt( predictionEntity.getCreatedAt() )
                .totalScore( predictionEntity.getTotalScore() )
                .scoredAt( scoredAt )
                .scores( scoreDtos )
                .kospiChange( scored ? scoreService.findChange( ScoreService.KOSPI , day ) : null )
                .kosdaqChange( scored ? scoreService.findChange( ScoreService.KOSDAQ , day ) : null )
                .ecosAt( scored ? scoreService.findEcosAt( day ) : null )
                .feedback( predictionEntity.getFeedback() )
                .model( first == null ? null : first.getModel() )
                .feedbackAt( first == null ? null : first.getCreatedAt() )
                .build();
    }


//  방향 , 범위 확인 ( 방향은 3개 중 하나 , 범위는 -30 ~ 30 안에서 아래 <= 위 )
//      List.of 로 만든 목록은 contains( null ) 을 물으면 예외를 던져서 null 을 먼저 거른다
    private boolean checkIndex( String direction , BigDecimal low , BigDecimal high ){
        if( direction == null || DIRECTIONS.contains( direction ) == false ){ return false; }
        if( low == null || high == null ){ return false; }
        if( low.compareTo( high ) > 0 ){ return false; }
        if( low.compareTo( LIMIT.negate() ) < 0 || high.compareTo( LIMIT ) > 0 ){ return false; }
        return true;
    }


//  그날 이슈 ( 그날 마지막으로 성공한 이슈 묶기 회차 , 보통 16시 5분 장 마감 뒤 회차 , 순위 10위까지 )
    private List<IssueDto> findDayIssues( LocalDate day ){
        List<RunEntity> dayRuns = runRepository.findByJobAndScheduledForGreaterThanEqualAndScheduledForLessThanOrderByScheduledForAscRunIdDesc(
                IssueService.JOB , day.atStartOfDay() , day.plusDays( 1 ).atStartOfDay() );
        RunEntity last = null;
        for( RunEntity dayRun : dayRuns ){
            if( dayRun.getStatus().equals( "성공" ) ){ last = dayRun; }
        }
        List<IssueDto> issueDtos = new ArrayList<>();
        if( last == null ){ return issueDtos; }
        for( IssueEntity issueEntity : issueRepository.findByRunIdOrderByRankingAsc( last.getRunId() ) ){
            if( issueDtos.size() >= DAY_ISSUE_MAX ){ break; }
            issueDtos.add( IssueDto.from( issueEntity , new ArrayList<>() ) );
        }
        return issueDtos;
    }


//  그날 업종 등락률 ( KRX , 높은 순서 )
    private List<IndicatorDto> findSectors( LocalDate day ){
        List<IndicatorDto> indicatorDtos = new ArrayList<>();
        for( IndicatorEntity indicatorEntity : indicatorRepository.findBySourceAndTradeDateOrderByValueDesc( "KRX" , day ) ){
            indicatorDtos.add( IndicatorDto.from( indicatorEntity ) );
        }
        return indicatorDtos;
    }
}
