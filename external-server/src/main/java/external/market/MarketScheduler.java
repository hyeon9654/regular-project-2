package external.market;

import java.time.LocalDateTime;
import java.time.LocalTime;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import external.market.service.EcosService;
import external.market.service.FeedbackService;
import external.market.service.IssueService;
import external.market.service.KrxService;
import external.market.service.PredictionService;
import external.market.service.RunService;
import external.market.service.ScoreService;
import external.market.service.TelegramService;
import external.market.service.TradeDayService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    시황 예약 작업

    [1] 거래일 아침 8시 ( 한국 시각 ) 에 ECOS , KRX 를 수집한다 ( 시황 예시 데이터의 run 시각과 같음 )
    [2] 거래일 6시부터 18시까지 10분마다 텔레그램 공개 채널 글을 수집한다 ( 12-22 , 그 전에는 7시 · 16시 두 번 )
        "0 0/10 6-17 * * MON-FRI" ==>> 월~금 6시 0분부터 17시 50분까지 10분마다 , 18시 0분은 예약 하나를 더 붙였다
        @Scheduled 를 한 메소드에 두 번 붙이면 두 예약 모두 그 메소드를 부른다
    [3] @Scheduled (cron = "초 분 시 일 월 요일") : 정한 시각마다 스프링이 메소드를 저절로 부른다
        "0 0 8 * * MON-FRI" ==>> 월~금 8시 0분 0초 , zone 은 서버 컴퓨터 시각과 상관없이 한국 시각으로
        scheduler = "marketTaskScheduler" : 시황 작업만 도는 스레드에서 ( MarketConfig , 팀원 예약 작업을 늦추지 않게 )
    [4] 인증키가 없거나 텔레그램 수집을 안 켰으면 아무 일도 안 한다 ( 키를 안 넣은 팀원 컴퓨터 )
    [5] 30분마다 ECOS , KRX 의 오늘 회차가 자료 없음인지 보고 , 그렇다면 17시 30분까지 다시 받는다 ( RunService )
        "0 0/30 8-17 * * MON-FRI" ==>> 월~금 8시 0분부터 17시 30분까지 0분 , 30분 ( 0/30 : 0분부터 30분 간격 , 8-17 : 8시부터 17시까지 )
        12-16 매일에서 평일 낮으로 좁혔다 ( 밤 , 주말에는 새 값이 거의 안 들어와 할 일이 없다 , 주말에 누른 수동 다시 실행이 또 자료 없음이면 직원이 다시 누른다 )
    [6] 거래일 6시 5분부터 18시 5분까지 10분마다 서버3 시황 ( ai-server 의 market ) 에 이슈 묶기를 부탁한다 ( 텔레그램 수집 5분 뒤 , IssueService )
        시황 Redis 설정 ( ai.jobs.redis.url ) 을 안 넣은 컴퓨터는 쉰다
    [7] 채점 : 8시 ECOS 수집 뒤 , 30분마다 다시 확인한 뒤 ( 대상일 값이 들어온 예측만 채점 , ScoreService )
    [8] 거래일 8시 40분 : 채점은 끝났고 AI 피드백이 없는 예측이 있으면 서버3 시황에 AI 피드백을 부탁한다 ( FeedbackService )
        늦게 채점된 예측은 9시부터 17시 30분까지 30분마다 다시 확인할 때 부탁한다
    [9] 회차 시각은 가장 가까운 분 ( TradeDayService.scheduledMinute , 12-22 예약이 1초 일찍 돌면 06:59 회차가 되던 것을 고침 )
*/

@Slf4j
@Component
@RequiredArgsConstructor
public class MarketScheduler {

    private final TradeDayService tradeDayService;
    private final EcosService ecosService;
    private final KrxService krxService;
    private final TelegramService telegramService;
    private final RunService runService;
    private final IssueService issueService;
    private final ScoreService scoreService;
    private final PredictionService predictionService;
    private final FeedbackService feedbackService;

//  AI 피드백을 30분마다 다시 확인하기 시작하는 시각 ( 8시 40분 예약 뒤 )
    private static final LocalTime FEEDBACK_RECHECK_START = LocalTime.of( 9 , 0 );


//  [1] 거래일 아침 8시 : ECOS , KRX 수집
    @Scheduled (cron = "0 0 8 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    public void morning(){

    //  1. 인증키가 하나도 없으면 쉰다 ( 시황 표가 없는 팀원 DB 도 건드리지 않는다 )
        if( ecosService.hasKey() == false && krxService.hasKey() == false ){ return; }

    //  2. 휴장일이면 쉰다 ( 토 , 일은 cron 에서 이미 뺐다 )
        if( tradeDayService.isTradeDay( tradeDayService.today() ) == false ){ return; }

    //  3. ECOS 수집 ( 저장이 실패해도 KRX 는 한다 )
        if( ecosService.hasKey() ){
            try{
                ecosService.collect();
            }catch( Exception e ){
                log.warn( "ECOS 저장 실패 {}" , e.getMessage() );
            }
            score();
        }

    //  4. KRX 수집
        if( krxService.hasKey() ){
            try{
                krxService.collect();
            }catch( Exception e ){
                log.warn( "KRX 저장 실패 {}" , e.getMessage() );
            }
        }
    }


//  [2] 거래일 6시 ~ 18시 10분마다 : 텔레그램 수집 ( 5분 뒤 이슈 묶기에 쓴다 )
    @Scheduled (cron = "0 0/10 6-17 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    @Scheduled (cron = "0 0 18 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    public void telegramRound(){

    //  1. 수집을 안 켰으면 쉰다 ( 시황 표가 없는 팀원 DB 도 건드리지 않는다 )
        if( telegramService.isOn() == false ){ return; }

    //  2. 휴장일이면 쉰다
        if( tradeDayService.isTradeDay( tradeDayService.today() ) == false ){ return; }

    //  3. 수집 ( 읽는 범위는 회차 시각으로 정한다 : 마지막으로 읽은 회차 10분 전부터 )
        try{
            telegramService.collect( telegramService.since( tradeDayService.scheduledMinute() ) );
        }catch( Exception e ){
            log.warn( "텔레그램 저장 실패 {}" , e.getMessage() );
        }
    }


//  [3] 월~금 8시 ~ 17시 30분 , 30분마다 : ECOS , KRX 자료 없음 다시 확인 ( 인증키가 없으면 DB 도 보지 않는다 ) , 채점 , AI 피드백 다시 확인
    @Scheduled (cron = "0 0/30 8-17 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    public void recheck(){
        try{
            runService.recheck();
        }catch( Exception e ){
            log.warn( "다시 확인 실패 {}" , e.getMessage() );
        }

    //  ECOS 를 다시 받았으면 채점 , 늦게 채점된 예측은 AI 피드백 부탁
        if( ecosService.hasKey() ){ score(); }
        if( issueService.hasJobQueue() == false ){ return; }
        LocalTime time = tradeDayService.scheduledMinute().toLocalTime();
        if( time.isBefore( FEEDBACK_RECHECK_START ) || time.isAfter( RunService.RECHECK_END ) ){ return; }
        feedback();
    }


//  [4] 거래일 6시 5분 ~ 18시 5분 10분마다 : 서버3 에 이슈 묶기 부탁 ( 텔레그램 수집 5분 뒤 )
//      서버3 담당자 작업 큐에 부탁하면 서버3 일꾼이 묶고 결과를 결과 칸에 쓴다 ( MarketJobResults 가 저장 )
    @Scheduled (cron = "0 5/10 6-17 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    @Scheduled (cron = "0 5 18 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    public void issueRound(){

    //  1. 시황 Redis 설정이 없으면 쉰다 ( 시황 표가 없는 팀원 DB 도 건드리지 않는다 )
        if( issueService.hasJobQueue() == false ){ return; }

    //  2. 휴장일이면 쉰다
        if( tradeDayService.isTradeDay( tradeDayService.today() ) == false ){ return; }

    //  3. 부탁 ( 회차 시각은 6시 5분 , 6시 15분 ... , 묶을 글 범위는 서버3 이 이 시각으로 서버1 에 묻는다 )
        try{
            issueService.start( tradeDayService.scheduledMinute() );
        }catch( Exception e ){
            log.warn( "이슈 묶기 부탁 실패 {}" , e.getMessage() );
        }
    }

//  [5] 거래일 8시 40분 : AI 피드백 부탁 ( 8시 채점 뒤 )
    @Scheduled (cron = "0 40 8 * * MON-FRI" , zone = "Asia/Seoul" , scheduler = "marketTaskScheduler")
    public void feedbackMorning(){
        feedback();
    }


//  채점 ( 대상일 값이 들어온 예측만 , 몇 개를 채점했는지 로그 )
    private void score(){
        try{
            int count = scoreService.scorePending();
            if( count > 0 ){ log.info( "채점 {}개" , count ); }
        }catch( Exception e ){
            log.warn( "채점 실패 {}" , e.getMessage() );
        }
    }


//  AI 피드백 부탁 ( 8시 40분 , 30분마다 다시 확인 같은 순서 )
    private void feedback(){
    //  1. 시황 Redis 설정이 없으면 쉰다 ( 시황 표가 없는 팀원 DB 도 건드리지 않는다 )
        if( issueService.hasJobQueue() == false ){ return; }
    //  2. 휴장일이면 쉰다
        if( tradeDayService.isTradeDay( tradeDayService.today() ) == false ){ return; }
    //  3. 피드백을 기다리는 예측이 있을 때만 부탁 ( 회차 시각은 지금 시각 , 가장 가까운 분 )
        try{
            if( predictionService.hasPending() ){
                LocalDateTime scheduledFor = tradeDayService.scheduledMinute();
                feedbackService.start( scheduledFor );
            }
        }catch( Exception e ){
            log.warn( "AI 피드백 부탁 실패 {}" , e.getMessage() );
        }
    }

}
