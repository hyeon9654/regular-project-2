package external.market.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import external.market.model.dto.IndicatorDto;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    ECOS ( 한국은행 경제통계 ) 수집 ( 파이썬 market-server/ecos_service.py 를 옮김 )

    [1] 코스피 · 코스닥 종가 , 코스피 외국인 순매수 , 원/달러 환율 , 국고채 3년 값을 받아 온다
    [2] 주소 모양
        https://ecos.bok.or.kr/api/StatisticSearch/인증키/json/kr/시작번호/끝번호/통계표코드/주기/시작일/끝일/항목코드
        *** 인증키가 주소 안에 들어간다 ==>> 주소와 통신 오류 내용을 로그에 남기지 않는다 ***
    [3] 오늘부터 7일 전까지 받는다 ( 주말 , 휴장일이 끼어 있어서 넉넉하게 , 이미 받은 날은 IndicatorService 가 거른다 )
    [4] 앞 거래일 ( 전날 ) 값이 5개 항목 모두 와야 성공 , 하나라도 없으면 자료 없음
        항목마다 올라오는 시각이 달라서 ( 국고채는 그날 저녁에 그날 값이 있다 ) 아침에는 일부만 와 있을 수 있다
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class EcosService {

    private static final String BASE_URL = "https://ecos.bok.or.kr/api/StatisticSearch/";
    private static final int DAYS = 7;

//  날짜 <==>> "20261201" 모양 글자
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern( "yyyyMMdd" );

//  받아 올 항목 목록 ( 파이썬 self.items 와 같음 )
//  통계표코드 802Y001 : 주식시장(일) , 731Y001 : 주요국 통화의 대원화환율 , 817Y002 : 시장금리(일별)
//  항목코드는 ECOS 의 StatisticItemList API 로 확인한 값
    private static final List<Map<String,String>> ITEMS = List.of(
            Map.of( "code" , "KOSPI"    , "stat_code" , "802Y001" , "item_code" , "0001000" ) ,     // KOSPI지수
            Map.of( "code" , "KOSDAQ"   , "stat_code" , "802Y001" , "item_code" , "0089000" ) ,     // KOSDAQ지수
            Map.of( "code" , "FRGN_NET" , "stat_code" , "802Y001" , "item_code" , "0030000" ) ,     // 외국인 순매수(유가증권시장) , 억원
            Map.of( "code" , "USDKRW"   , "stat_code" , "731Y001" , "item_code" , "0000001" ) ,     // 원/미국달러(매매기준율)
            Map.of( "code" , "KTB3Y"    , "stat_code" , "817Y002" , "item_code" , "010200000" )     // 국고채(3년) , 연%
    );

    private final RestClient marketClient;              // MarketConfig 의 marketClient ( 필드 이름으로 골라진다 )
    private final TradeDayService tradeDayService;
    private final IndicatorService indicatorService;

//  설정 파일의 ECOS 인증키 ( 없으면 빈 글자 ==>> 수집하지 않는다 )
    @Value ("${market.ecos.api-key:}")
    private String apiKey;


//  [1] 인증키가 있는지 ( 키를 안 넣은 팀원 컴퓨터에서는 수집하지 않는다 )
    public boolean hasKey(){
        return apiKey != null && apiKey.isBlank() == false;
    }


//  [2] 항목 하나의 기간 값 받아 오기
    public List<IndicatorDto> fetch( Map<String,String> item , LocalDate start , LocalDate end ){

    //  1. 주소 만들기 ( 인증키가 들어 있으니 출력하지 않는다 )
        String url = BASE_URL + apiKey + "/json/kr/1/100/";
        url += item.get( "stat_code" ) + "/D/" + start.format( YMD ) + "/" + end.format( YMD ) + "/" + item.get( "item_code" );

    //  2. 보내고 받기 ( 받은 JSON ==>> Map , 4xx · 5xx 응답이면 오류 )
        Map<String,Object> body = marketClient.get()
                .uri( url )
                .retrieve()
                .body( Map.class );

    //  3. 자료가 없으면 { "RESULT" : { "CODE" : "INFO-200" , "MESSAGE" : "해당하는 데이터가 없습니다." } }
        if( body == null ){ throw new IllegalStateException( "ECOS 응답이 비었음" ); }
        if( body.containsKey( "StatisticSearch" ) == false ){
            Map<String,Object> result = (Map<String,Object>) body.get( "RESULT" );
            if( result == null ){ throw new IllegalStateException( "ECOS 응답 모양이 다름" ); }
        //  INFO-200 : 그 기간에 자료가 없음 ( 주말 , 휴장일 ) ==>> 빈 목록
            if( "INFO-200".equals( result.get( "CODE" ) ) ){ return new ArrayList<>(); }
        //  그 밖의 코드 : 인증키 오류 등 ==>> 오류를 일으켜서 실패로 처리
            throw new IllegalStateException( "ECOS 오류 " + result.get( "CODE" ) + " " + result.get( "MESSAGE" ) );
        }

    //  4. 자료가 있으면 'StatisticSearch' 안에 'row' 목록이 있다
        Map<String,Object> search = (Map<String,Object>) body.get( "StatisticSearch" );
        List<Map<String,Object>> rowList = (List<Map<String,Object>>) search.get( "row" );

        List<IndicatorDto> dtoList = new ArrayList<>();
        for( Map<String,Object> row : rowList ){
            dtoList.add( IndicatorDto.builder()
                    .code( item.get( "code" ) )
                    .tradeDate( LocalDate.parse( (String) row.get( "TIME" ) , YMD ) )      // "20261130" ==>> 2026-11-30
                    .value( new BigDecimal( (String) row.get( "DATA_VALUE" ) ) )           // "2617.85" ==>> 2617.85
                    .source( "ECOS" )
                    .build() );
        }
        return dtoList;
    }


//  [3] 전체 항목 받아서 저장 ( MarketScheduler 가 거래일 아침 8시에 , RunService 가 다시 실행할 때 부른다 )
    public Map<String,Object> collect(){
        return collect( false );
    }


//  [4] 30분마다 다시 확인 ( RunService 가 부른다 , 그대로 자료 없음이고 새 값도 없으면 회차 줄을 남기지 않는다 )
    public Map<String,Object> recheck(){
        return collect( true );
    }


//  [5] 전체 항목 받아서 저장 ( recheck : 30분마다 다시 확인한 것인지 )
    private Map<String,Object> collect( boolean recheck ){

    //  1. 작업 시각 , 받으려는 거래일 ( 오늘의 앞 거래일 ) , 받을 기간 ( 오늘부터 7일 전까지 )
        LocalDateTime scheduledFor = tradeDayService.nowMinute();
        LocalDate end = tradeDayService.today();
        LocalDate tradeDate = tradeDayService.previousTradeDay( end );
        LocalDate start = end.minusDays( DAYS );
    //  긴 연휴 뒤에는 앞 거래일이 7일 전보다 앞일 수 있어서 , 그때는 앞 거래일부터 받는다
        if( tradeDate.isBefore( start ) ){ start = tradeDate; }

    //  2. 항목마다 받기 ( 오류가 나면 거기서 멈추고 , 받은 것까지 저장하고 결과는 실패 )
        List<IndicatorDto> dtoList = new ArrayList<>();
        boolean failed = false;
        try{
            for( Map<String,String> item : ITEMS ){
                dtoList.addAll( fetch( item , start , end ) );
            }
        }catch( RestClientResponseException e ){
        //  4xx · 5xx 응답 : 오류 내용에 인증키가 든 주소가 있어서 상태 번호만 남긴다
            log.warn( "ECOS 응답 오류 {}" , e.getStatusCode().value() );
            failed = true;
        }catch( RestClientException e ){
        //  연결 실패 , 시간 초과 : 종류만 남긴다 ( 파이썬 type( e ).__name__ 과 같음 )
            log.warn( "ECOS 연결 실패 {}" , e.getClass().getSimpleName() );
            failed = true;
        }catch( Exception e ){
        //  그 밖의 오류 ( 위에서 일으킨 ECOS 오류 , 숫자 바꾸기 실패 등 )
            log.warn( "ECOS 수집 실패 {}" , e.getMessage() );
            failed = true;
        }

    //  3. 앞 거래일 값이 5개 항목 모두 왔는지 ( ECOS 는 이미 저장한 날 값도 기간 안이면 다시 보내 준다 )
        boolean complete = hasAll( dtoList , tradeDate );

    //  4. 저장 ( 회차 한 줄 + 새 값 )
        Map<String,Object> result = indicatorService.save( "ECOS" , scheduledFor , failed , complete , recheck , dtoList );
        log.info( "ECOS 수집 {}" , result );
        return result;
    }


//  [6] 이 거래일 값이 항목마다 다 있는지 ( 하나라도 없으면 false )
    private boolean hasAll( List<IndicatorDto> dtoList , LocalDate tradeDate ){
        for( Map<String,String> item : ITEMS ){
            boolean found = false;
            for( IndicatorDto dto : dtoList ){
                if( dto.getCode().equals( item.get( "code" ) ) && dto.getTradeDate().equals( tradeDate ) ){ found = true; }
            }
            if( found == false ){ return false; }
        }
        return true;
    }

}
