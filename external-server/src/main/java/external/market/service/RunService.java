package external.market.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import external.market.model.dto.RunDto;
import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    작업 회차 ( 관리 화면 T6 작업 기록 , T1 오늘 작업 )

    [1] 최근 회차 10개 조회 ( ECOS , KRX 는 받으려던 거래일과 30분 뒤 다시 확인하는지를 붙인다 )
        12-22 텔레그램 , 이슈 묶기는 거래일 6시 ~ 18시 10분마다 돌아서 최근 10줄을 다 차지한다 ==>> 두 작업은 최근 2줄씩만 넣는다
        하루 회차 모두 조회 ( T1 오늘 작업 , 붙이는 값은 같다 )
    [2] 다시 실행 : 자료 없음 회차의 작업을 지금 한 번 더 돌린다 ( 새 회차 한 줄이 생긴다 )
        ECOS , KRX , 텔레그램은 서버1 이 바로 돌리고 , 이슈 묶기 , AI 피드백은 서버3 시황 에 같은 회차 시각으로 다시 부탁한다
        ( 서버3 시황 은 뒤에서 일하고 끝나면 새 회차 줄을 남긴다 , AI 피드백도 같은 방식 )
    [3] 30분마다 다시 확인 : ECOS , KRX 의 가장 최근 회차가 오늘 자료 없음이면 17시 30분까지 다시 받는다 ( MarketScheduler 가 부른다 )
        그대로 자료 없음이고 새 값도 없으면 회차 줄을 남기지 않는다 ( IndicatorService )

    바깥 API 를 부르는 동안 DB 연결을 붙잡지 않도록 이 클래스에는 @Transactional 을 걸지 않는다
    ( 저장은 IndicatorService.save , MessageService.save 가 자기 @Transactional 로 한다 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class RunService {

//  다시 확인하는 마지막 시각 ( 이 시각까지 30분마다 )
    public static final LocalTime RECHECK_END = LocalTime.of( 17 , 30 );

//  T6 최근 회차 수 , 10분마다 도는 작업 ( 이 작업들은 최근 2줄씩만 )
    private static final int RECENT = 10;
    private static final List<String> FREQUENT_JOBS = List.of( TelegramService.JOB , IssueService.JOB );

    private final RunRepository runRepository;
    private final EcosService ecosService;
    private final KrxService krxService;
    private final TradeDayService tradeDayService;
    private final TelegramService telegramService;
    private final IssueService issueService;
    private final FeedbackService feedbackService;


//  [1] 최근 회차 10개 ( T6 작업 기록 , ECOS , KRX 는 받으려던 거래일과 30분 뒤 다시 확인하는지도 함께 )
    public List<RunDto> findRecent(){

    //  1. 10분마다 도는 작업을 뺀 최근 10줄 , 10분마다 도는 작업은 작업마다 최근 2줄
        List<RunEntity> runEntities = new ArrayList<>( runRepository.findTop10ByJobNotInOrderByRunIdDesc( FREQUENT_JOBS ) );
        for( String job : FREQUENT_JOBS ){
            runEntities.addAll( runRepository.findTop2ByJobOrderByRunIdDesc( job ) );
        }

    //  2. 번호가 큰 것 ( 나중에 생긴 것 ) 부터 다시 줄 세우고 10줄만 ==>> DTO
    //     sort( ( a , b ) -> ... ) : 두 줄을 견줘 음수면 a 가 앞 , Long.compare( b , a ) 는 큰 번호가 앞
        runEntities.sort( ( a , b ) -> Long.compare( b.getRunId() , a.getRunId() ) );
        if( runEntities.size() > RECENT ){ runEntities = runEntities.subList( 0 , RECENT ); }
        return toDtos( runEntities );
    }

//  [1-1] 하루 회차 모두 ( T1 오늘 작업 : 예정 시각이 그날인 회차 , 다시 실행 · 다시 확인으로 생긴 줄도 함께 )
    public List<RunDto> findDay( LocalDate date ){
    //  그날 0시부터 다음 날 0시 전까지 ( 최근 것부터 ) ==>> DTO
        return toDtos( runRepository.findByScheduledForGreaterThanEqualAndScheduledForLessThanOrderByRunIdDesc( date.atStartOfDay() , date.plusDays( 1 ).atStartOfDay() ) );
    }

//  [1-2] 엔티티 ==>> DTO ( 받으려던 거래일 , 30분 뒤 다시 확인하는지를 붙인다 )
//        목록은 최근 것부터라 , 작업마다 처음 나온 줄이 그 작업의 가장 최근 회차다 ( 다시 확인은 가장 최근 회차만 )
    private List<RunDto> toDtos( List<RunEntity> runEntities ){
        LocalDateTime now = tradeDayService.nowMinute();
        List<String> seenJobs = new ArrayList<>();
        List<RunDto> runDtos = new ArrayList<>();
        for( RunEntity runEntity : runEntities ){

        //  받으려던 거래일 ( ECOS , KRX 만 , 회차 날짜의 앞 거래일 )
            LocalDate tradeDate = null;
            if( runEntity.getJob().equals( "ECOS" ) || runEntity.getJob().equals( "KRX" ) ){
                tradeDate = tradeDayService.previousTradeDay( runEntity.getScheduledFor().toLocalDate() );
            }

        //  30분 뒤 다시 확인하는지 ( 그 작업의 가장 최근 회차 , 다시 확인할 수 있는 회차 , 17시 30분 전 )
            boolean latest = seenJobs.contains( runEntity.getJob() ) == false;
            seenJobs.add( runEntity.getJob() );
            boolean recheck = latest && canRecheck( runEntity , now ) && now.toLocalTime().isBefore( RECHECK_END );

            runDtos.add( RunDto.from( runEntity , tradeDate , recheck ) );
        }
        return runDtos;
    }


//  [2] 다시 실행 ( 다시 돌렸으면 true , 다시 돌릴 수 없는 회차면 false )
    public boolean retry( Long runId ){

    //  1. 회차 찾기
        if( runId == null ){ return false; }
        Optional<RunEntity> optional = runRepository.findById( runId );
        if( optional.isPresent() == false ){ return false; }
        RunEntity runEntity = optional.get();

    //  2. 자료 없음 회차만 ( 화면도 자료 없음 줄에만 다시 실행 버튼이 있다 )
        if( runEntity.getStatus().equals( "자료 없음" ) == false ){ return false; }

    //  3. 작업마다 다시 돌리기 ( 인증키가 없거나 텔레그램 수집을 안 켰으면 못 한다 )
        try{
            if( runEntity.getJob().equals( "ECOS" ) && ecosService.hasKey() ){
            //  ECOS 는 늘 오늘부터 7일 전까지 받아서 , 그 회차가 못 받은 날도 들어 있다
                ecosService.collect();
                return true;
            }
            if( runEntity.getJob().equals( "KRX" ) && krxService.hasKey() ){
            //  KRX 는 그 회차가 받으려던 날 ( 그 회차 날짜의 앞 거래일 ) 을 다시 받는다
                LocalDate tradeDate = tradeDayService.previousTradeDay( runEntity.getScheduledFor().toLocalDate() );
                krxService.collect( tradeDate );
                return true;
            }
            if( runEntity.getJob().equals( "텔레그램" ) && telegramService.isOn() ){
            //  텔레그램은 그 회차와 같은 범위를 다시 읽는다 ( 아침 회차면 앞 거래일 7시부터 , 오후 회차면 그날 7시부터 )
                Map<String,Object> result = telegramService.collect( telegramService.since( runEntity.getScheduledFor() ) );
            //  지금 수집 중이거나 수집하는 채널이 없으면 결과에 status 가 없다 ==>> false
                return result.containsKey( "status" );
            }
            if( runEntity.getJob().equals( IssueService.JOB ) && issueService.hasJobQueue() ){
            //  이슈 묶기는 그 회차와 같은 시각 ( 같은 글 범위 ) 으로 서버3 시황 에 다시 부탁한다 ( 이미 묶는 중이면 false )
                return issueService.start( runEntity.getScheduledFor() );
            }
            if( runEntity.getJob().equals( FeedbackService.JOB ) && issueService.hasJobQueue() ){
            //  AI 피드백도 같은 시각으로 서버3 에 다시 부탁한다 ( 그사이 채점된 예측이 있으면 피드백한다 )
                return feedbackService.start( runEntity.getScheduledFor() );
            }
        }catch( Exception e ){
        //  저장하다 오류 ( 8시 수집과 겹쳐 같은 값을 두 번 넣으려 한 경우 등 )
            log.warn( "다시 실행 실패 {}" , e.getMessage() );
        }
        return false;
    }


//  [3] 30분마다 다시 확인 ( MarketScheduler 가 30분마다 부른다 )
    public void recheck(){

    //  1. 지금 시각 ( 17시 30분이 지났으면 쉰다 )
        LocalDateTime now = tradeDayService.nowMinute();
        if( now.toLocalTime().isAfter( RECHECK_END ) ){ return; }

    //  2. ECOS , KRX 마다 가장 최근 회차를 보고 다시 받기
        for( String job : List.of( "ECOS" , "KRX" ) ){

        //  인증키가 없으면 DB 도 보지 않는다 ( 시황 표가 없는 팀원 DB )
            if( hasKey( job ) == false ){ continue; }

            Optional<RunEntity> optional = runRepository.findTopByJobOrderByRunIdDesc( job );
            if( optional.isPresent() == false ){ continue; }
            RunEntity runEntity = optional.get();

        //  자료 없음인 오늘 회차만 , 이번 확인 시각보다 앞에 생긴 회차만 ( 8시 수집과 같은 8시면 8시 30분에 본다 )
            if( canRecheck( runEntity , now ) == false ){ continue; }
            if( runEntity.getScheduledFor().isBefore( now ) == false ){ continue; }

            try{
                if( job.equals( "ECOS" ) ){
                    ecosService.recheck();
                }else{
                //  KRX 는 그 회차가 받으려던 날 ( 회차 날짜의 앞 거래일 ) 을 다시 받는다
                    krxService.recheck( tradeDayService.previousTradeDay( runEntity.getScheduledFor().toLocalDate() ) );
                }
            }catch( Exception e ){
            //  저장하다 오류가 나도 다음 작업은 다시 확인한다
                log.warn( "다시 확인 실패 {} {}" , job , e.getMessage() );
            }
        }
    }


//  [4] 다시 확인할 수 있는 회차인지 ( 자료 없음인 ECOS , KRX 의 오늘 회차 , 인증키가 있음 )
    private boolean canRecheck( RunEntity runEntity , LocalDateTime now ){
        if( runEntity.getStatus().equals( "자료 없음" ) == false ){ return false; }
        if( hasKey( runEntity.getJob() ) == false ){ return false; }
        return runEntity.getScheduledFor().toLocalDate().equals( now.toLocalDate() );
    }


//  [5] 이 작업의 인증키가 있는지 ( ECOS , KRX 만 , 나머지 작업은 다시 확인하지 않으므로 false )
    private boolean hasKey( String job ){
        if( job.equals( "ECOS" ) ){ return ecosService.hasKey(); }
        if( job.equals( "KRX" ) ){ return krxService.hasKey(); }
        return false;
    }

}
