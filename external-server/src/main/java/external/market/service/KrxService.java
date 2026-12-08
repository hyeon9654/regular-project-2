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
    KRX ( 한국거래소 ) Open API 수집 ( 파이썬 market-server/krx_service.py 를 옮김 )

    [1] 코스피 업종 24개의 하루 등락률(%) 을 받아 온다
    [2] 주소 모양 : https://data-dbg.krx.co.kr/svc/apis/idx/kospi_dd_trd?basDd=거래일
        인증키는 ECOS 와 달리 주소가 아니라 요청 머리글 ( header ) 의 AUTH_KEY 에 담아 보낸다
    *** 약관 : 직원 화면에만 쓰고 "한국거래소 통계정보" 로 출처 표시 , 회원 앱에는 보내지 않음 ***
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class KrxService {

    private static final String BASE_URL = "https://data-dbg.krx.co.kr/svc/apis/idx/kospi_dd_trd";

//  날짜 ==>> "20261127" 모양 글자
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern( "yyyyMMdd" );

//  코스피 업종 24개 ( KOSPI 시리즈 54개 지수 중 업종 지수만 )
//  예측 화면에서 강세 / 약세 업종으로 고르는 목록과 같다
    public static final List<String> SECTORS = List.of(
            "음식료·담배" , "섬유·의류" , "종이·목재" , "화학" , "제약" , "비금속" ,
            "금속" , "기계·장비" , "전기전자" , "의료·정밀기기" , "운송장비·부품" , "유통" ,
            "전기·가스" , "건설" , "운송·창고" , "통신" , "금융" , "증권" ,
            "보험" , "일반서비스" , "제조" , "오락·문화" , "IT 서비스" , "부동산"
    );

    private final RestClient marketClient;              // MarketConfig 의 marketClient ( 필드 이름으로 골라진다 )
    private final TradeDayService tradeDayService;
    private final IndicatorService indicatorService;

//  설정 파일의 KRX 인증키 ( 없으면 빈 글자 ==>> 수집하지 않는다 )
    @Value ("${market.krx.api-key:}")
    private String apiKey;


//  [1] 인증키가 있는지
    public boolean hasKey(){
        return apiKey != null && apiKey.isBlank() == false;
    }


//  [2] 하루치 KOSPI 시리즈 지수 받아 오기
    public List<Map<String,Object>> fetch( LocalDate tradeDate ){

    //  1. 주소 만들기
        String url = BASE_URL + "?basDd=" + tradeDate.format( YMD );

    //  2. 보내고 받기 ( 인증키는 머리글에 , 200 이 아니면 오류 : 401 · 403 은 키 오류나 이용 신청 안 된 API )
        Map<String,Object> body = marketClient.get()
                .uri( url )
                .header( "AUTH_KEY" , apiKey )
                .retrieve()
                .body( Map.class );

    //  3. 주말 , 휴장일 , 아직 안 나온 날은 { "OutBlock_1" : [ ] } 빈 목록
        if( body == null || body.get( "OutBlock_1" ) == null ){
            throw new IllegalStateException( "KRX 응답에 OutBlock_1 이 없음" );
        }
        return (List<Map<String,Object>>) body.get( "OutBlock_1" );
    }


//  [3] 앞 거래일 업종 값 받아서 저장 ( MarketScheduler 가 거래일 아침 8시에 부른다 )
//  월요일이면 금요일 , 휴장일 다음 날이면 휴장일 앞 거래일 ( TradeDayService )
    public Map<String,Object> collect(){
        LocalDate tradeDate = tradeDayService.previousTradeDay( tradeDayService.today() );
        return collect( tradeDate , false );
    }


//  [4] 이 거래일 업종 값 받아서 저장 ( RunService 가 다시 실행할 때 부른다 )
    public Map<String,Object> collect( LocalDate tradeDate ){
        return collect( tradeDate , false );
    }


//  [5] 30분마다 다시 확인 ( RunService 가 부른다 , 그대로 자료 없음이고 새 값도 없으면 회차 줄을 남기지 않는다 )
    public Map<String,Object> recheck( LocalDate tradeDate ){
        return collect( tradeDate , true );
    }


//  [6] 이 거래일 업종 값 받아서 저장 ( recheck : 30분마다 다시 확인한 것인지 )
    private Map<String,Object> collect( LocalDate tradeDate , boolean recheck ){

    //  1. 작업 시각
        LocalDateTime scheduledFor = tradeDayService.nowMinute();

    //  2. 받아서 54개 지수 중 업종 24개만 고르기
        List<IndicatorDto> dtoList = new ArrayList<>();
        boolean failed = false;
        try{
            List<Map<String,Object>> rowList = fetch( tradeDate );
            for( Map<String,Object> row : rowList ){
                String name = String.valueOf( row.get( "IDX_NM" ) );
                if( SECTORS.contains( name ) ){
                    dtoList.add( IndicatorDto.builder()
                            .code( "업종:" + name )
                            .tradeDate( tradeDate )
                            .value( new BigDecimal( String.valueOf( row.get( "FLUC_RT" ) ) ) )     // 등락률 "8.56" ==>> 8.56
                            .source( "KRX" )
                            .build() );
                }
            }
        //  24개보다 적으면 KRX 에서 업종 이름이 바뀌었을 수 있으니 알려 주기 ( 0개는 자료 없음 )
            if( dtoList.size() > 0 && dtoList.size() < SECTORS.size() ){
                log.warn( "확인 필요 : 업종 {}개만 받음" , dtoList.size() );
            }
        }catch( RestClientResponseException e ){
        //  4xx · 5xx 응답 : 상태 번호만 남긴다
            log.warn( "KRX 응답 오류 {}" , e.getStatusCode().value() );
            failed = true;
        }catch( RestClientException e ){
        //  연결 실패 , 시간 초과 : 종류만 남긴다
            log.warn( "KRX 연결 실패 {}" , e.getClass().getSimpleName() );
            failed = true;
        }catch( Exception e ){
        //  그 밖의 오류 ( 응답 모양이 다름 , 숫자 바꾸기 실패 등 )
            log.warn( "KRX 수집 실패 {}" , e.getMessage() );
            failed = true;
        }

    //  3. 저장 ( 회차 한 줄 + 새 값 , KRX 는 하루치를 한 번에 주므로 업종 값이 왔으면 그날 값이 다 온 것 )
        Map<String,Object> result = indicatorService.save( "KRX" , scheduledFor , failed , dtoList.size() > 0 , recheck , dtoList );
        log.info( "KRX 수집 {}" , result );
        return result;
    }

}
