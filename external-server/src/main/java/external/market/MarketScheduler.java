package external.market;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import external.market.service.EcosService;
import external.market.service.IssueService;
import external.market.service.KrxService;
import external.market.service.RunService;
import external.market.service.TelegramService;
import external.market.service.TradeDayService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    시황 예약 작업

    [1] 거래일 아침 8시 ( 한국 시각 ) 에 ECOS , KRX 를 수집한다 ( 시황 예시 데이터의 run 시각과 같음 )
    [2] 거래일 아침 7시 , 점심 11시 50분 , 오후 4시에 텔레그램 공개 채널 글을 수집한다
        ( 이슈 화면 T2 의 07:00 · 11:50 · 16:00 수집 회차 , 장중시황 화면의 11:50 수집 )
    [3] @Scheduled (cron = "초 분 시 일 월 요일") : 정한 시각마다 스프링이 메소드를 저절로 부른다
        "0 0 8 * * MON-FRI" ==>> 월~금 8시 0분 0초 , zone 은 서버 컴퓨터 시각과 상관없이 한국 시각으로
    [4] 인증키가 없거나 텔레그램 수집을 안 켰으면 아무 일도 안 한다 ( 키를 안 넣은 팀원 컴퓨터 )
    [5] 30분마다 ECOS , KRX 의 오늘 회차가 자료 없음인지 보고 , 그렇다면 17시 30분까지 다시 받는다 ( RunService )
        "0 0/30 * * * *" ==>> 매일 0분 , 30분 ( 0/30 : 0분부터 30분 간격 ) , 수동 다시 실행이 주말에 남긴 자료 없음도 본다
    [6] 거래일 7시 5분 , 11시 55분 , 16시 5분에 서버4 ( 시황 , market-server ) 에 이슈 묶기를 부탁한다 ( 텔레그램 수집 5분 뒤 , IssueService )
        서버4 주소와 토큰을 안 넣은 컴퓨터는 쉰다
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


//  [1] 거래일 아침 8시 : ECOS , KRX 수집
    @Scheduled (cron = "0 0 8 * * MON-FRI" , zone = "Asia/Seoul")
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


//  [2] 거래일 아침 7시 : 텔레그램 수집 ( 7시 5분 이슈 묶기에 쓴다 )
    @Scheduled (cron = "0 0 7 * * MON-FRI" , zone = "Asia/Seoul")
    public void telegramMorning(){
        telegram();
    }


//  [3] 거래일 11시 50분 : 텔레그램 수집 ( 11시 55분 이슈 묶기 , AI 장중시황에 쓴다 )
    @Scheduled (cron = "0 50 11 * * MON-FRI" , zone = "Asia/Seoul")
    public void telegramNoon(){
        telegram();
    }


//  [4] 거래일 16시 : 텔레그램 수집 ( 16시 5분 이슈 묶기에 쓴다 )
    @Scheduled (cron = "0 0 16 * * MON-FRI" , zone = "Asia/Seoul")
    public void telegramAfternoon(){
        telegram();
    }


//  [5] 30분마다 : ECOS , KRX 자료 없음 다시 확인 ( 17시 30분까지 , 인증키가 없으면 DB 도 보지 않는다 )
    @Scheduled (cron = "0 0/30 * * * *" , zone = "Asia/Seoul")
    public void recheck(){
        try{
            runService.recheck();
        }catch( Exception e ){
            log.warn( "다시 확인 실패 {}" , e.getMessage() );
        }
    }


//  [6] 거래일 7시 5분 , 11시 55분 , 16시 5분 : 서버4 에 이슈 묶기 부탁 ( 텔레그램 수집 5분 뒤 )
//      서버4 는 바로 답하고 뒤에서 약 3분 묶은 뒤 결과를 서버1 에 보낸다
    @Scheduled (cron = "0 5 7 * * MON-FRI" , zone = "Asia/Seoul")
    public void issueMorning(){
        issue();
    }

    @Scheduled (cron = "0 55 11 * * MON-FRI" , zone = "Asia/Seoul")
    public void issueNoon(){
        issue();
    }

    @Scheduled (cron = "0 5 16 * * MON-FRI" , zone = "Asia/Seoul")
    public void issueAfternoon(){
        issue();
    }


//  텔레그램 수집 ( 아침 , 점심 , 오후 같은 순서 )
    private void telegram(){

    //  1. 수집을 안 켰으면 쉰다 ( 시황 표가 없는 팀원 DB 도 건드리지 않는다 )
        if( telegramService.isOn() == false ){ return; }

    //  2. 휴장일이면 쉰다
        if( tradeDayService.isTradeDay( tradeDayService.today() ) == false ){ return; }

    //  3. 수집 ( 읽는 범위는 지금 시각으로 정한다 : 아침이면 앞 거래일 7시부터 , 점심 · 오후면 그날 7시부터 )
        try{
            telegramService.collect( telegramService.since( tradeDayService.nowMinute() ) );
        }catch( Exception e ){
            log.warn( "텔레그램 저장 실패 {}" , e.getMessage() );
        }
    }


//  이슈 묶기 부탁 ( 아침 , 점심 , 오후 같은 순서 )
    private void issue(){

    //  1. 서버4 주소와 토큰이 없으면 쉰다 ( 시황 표가 없는 팀원 DB 도 건드리지 않는다 )
        if( issueService.hasServer4() == false ){ return; }

    //  2. 휴장일이면 쉰다
        if( tradeDayService.isTradeDay( tradeDayService.today() ) == false ){ return; }

    //  3. 부탁 ( 회차 시각은 지금 시각 7시 5분 , 11시 55분 , 16시 5분 , 묶을 글 범위는 서버4 가 이 시각으로 서버1 에 묻는다 )
        try{
            issueService.start( tradeDayService.nowMinute() );
        }catch( Exception e ){
            log.warn( "이슈 묶기 부탁 실패 {}" , e.getMessage() );
        }
    }

}
