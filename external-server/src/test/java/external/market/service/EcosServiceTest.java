package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import external.market.model.dto.IndicatorDto;

/*
    ECOS 수집 시험 ( 실제 ECOS 에 보내지 않는다 )

    MockRestServiceServer : RestClient 가 보내는 요청을 가로채서 , 미리 정한 답을 돌려주는 가짜 서버
    OutputCaptureExtension : 시험 중에 찍힌 로그를 모아 준다 ( 인증키가 로그에 안 나오는지 본다 )
    """ ~ """ : 여러 줄 글자 ( 자바 15 부터 )
*/

@ExtendWith (OutputCaptureExtension.class)
class EcosServiceTest {

    private static final String KEY = "test-ecos-key";
    private static final String URL = "https://ecos.bok.or.kr/api/StatisticSearch/" + KEY + "/json/kr/1/100/";
    private static final LocalDateTime TIME = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );

    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final IndicatorService indicatorService = mock( IndicatorService.class );

    private MockRestServiceServer server;
    private EcosService ecosService;

    @BeforeEach
    void setUp(){
    //  1. 가짜 서버를 끼운 RestClient
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo( builder ).build();

    //  2. 서비스 만들고 인증키 넣기 ( 시험에는 설정 파일이 없어서 @Value 대신 직접 )
        ecosService = new EcosService( builder.build() , tradeDayService , indicatorService );
        ReflectionTestUtils.setField( ecosService , "apiKey" , KEY );

    //  3. 오늘 2026-12-07 ( 월 ) 8시 , 앞 거래일은 12월 4일 ( 금 )
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.scheduledMinute() ).thenReturn( TIME );
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );
    }

//  행 하나짜리 ECOS 답
    private String oneRow( String time , String value ){
        return "{\"StatisticSearch\":{\"list_total_count\":1,\"row\":[{\"TIME\":\"" + time + "\",\"DATA_VALUE\":\"" + value + "\"}]}}";
    }

    @Test
    @DisplayName ("자료가 있으면 TIME , DATA_VALUE 를 날짜와 숫자로 바꾼다")
    void fetchRows(){
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0001000" ) )
              .andExpect( method( HttpMethod.GET ) )
              .andRespond( withSuccess( """
                      {"StatisticSearch":{"list_total_count":2,"row":[
                        {"STAT_CODE":"802Y001","ITEM_NAME1":"KOSPI지수","TIME":"20261203","DATA_VALUE":"2610.5"},
                        {"STAT_CODE":"802Y001","ITEM_NAME1":"KOSPI지수","TIME":"20261204","DATA_VALUE":"2617.85"}]}}
                      """ , MediaType.APPLICATION_JSON ) );

        Map<String,String> item = Map.of( "code" , "KOSPI" , "stat_code" , "802Y001" , "item_code" , "0001000" );
        List<IndicatorDto> dtoList = ecosService.fetch( item , LocalDate.of( 2026 , 11 , 30 ) , LocalDate.of( 2026 , 12 , 7 ) );

        assertEquals( 2 , dtoList.size() );
        assertEquals( "KOSPI" , dtoList.get( 1 ).getCode() );
        assertEquals( LocalDate.of( 2026 , 12 , 4 ) , dtoList.get( 1 ).getTradeDate() );
        assertEquals( new BigDecimal( "2617.85" ) , dtoList.get( 1 ).getValue() );
        assertEquals( "ECOS" , dtoList.get( 1 ).getSource() );
        server.verify();
    }

    @Test
    @DisplayName ("INFO-200 ( 자료 없음 ) 은 빈 목록 , 그 밖의 코드는 오류")
    void fetchResultCode(){
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0001000" ) )
              .andRespond( withSuccess( "{\"RESULT\":{\"CODE\":\"INFO-200\",\"MESSAGE\":\"해당하는 데이터가 없습니다.\"}}" , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0001000" ) )
              .andRespond( withSuccess( "{\"RESULT\":{\"CODE\":\"INFO-100\",\"MESSAGE\":\"인증키가 유효하지 않습니다.\"}}" , MediaType.APPLICATION_JSON ) );

        Map<String,String> item = Map.of( "code" , "KOSPI" , "stat_code" , "802Y001" , "item_code" , "0001000" );
        LocalDate start = LocalDate.of( 2026 , 11 , 30 );
        LocalDate end = LocalDate.of( 2026 , 12 , 7 );

        assertEquals( 0 , ecosService.fetch( item , start , end ).size() );
        IllegalStateException error = assertThrows( IllegalStateException.class , () -> ecosService.fetch( item , start , end ) );
        assertTrue( error.getMessage().contains( "INFO-100" ) );
        server.verify();
    }

    @Test
    @DisplayName ("5개 항목을 7일치씩 받아 모두 저장에 넘기고 , 앞 거래일 값이 다 왔다고 알린다 ( 파이썬과 같은 통계표 , 항목 코드 )")
    void collectAll(){
        String[] paths = {
                "802Y001/D/20261130/20261207/0001000" ,      // KOSPI
                "802Y001/D/20261130/20261207/0089000" ,      // KOSDAQ
                "802Y001/D/20261130/20261207/0030000" ,      // FRGN_NET
                "731Y001/D/20261130/20261207/0000001" ,      // USDKRW
                "817Y002/D/20261130/20261207/010200000"      // KTB3Y
        };
        for( String path : paths ){
            server.expect( requestTo( URL + path ) ).andRespond( withSuccess( oneRow( "20261204" , "-1234.5" ) , MediaType.APPLICATION_JSON ) );
        }

        ecosService.collect();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass( List.class );
        verify( indicatorService ).save( eq( "ECOS" ) , eq( TIME ) , eq( false ) , eq( true ) , eq( false ) , captor.capture() );
        List<IndicatorDto> dtoList = captor.getValue();
        assertEquals( 5 , dtoList.size() );
        assertEquals( "KTB3Y" , dtoList.get( 4 ).getCode() );
        assertEquals( new BigDecimal( "-1234.5" ) , dtoList.get( 2 ).getValue() );
        server.verify();
    }

    @Test
    @DisplayName ("앞 거래일 값이 한 항목이라도 없으면 다 오지 않았다고 알린다 ( 외국인 순매수만 12월 3일까지 )")
    void collectMissing(){
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0001000" ) ).andRespond( withSuccess( oneRow( "20261204" , "2617.85" ) , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0089000" ) ).andRespond( withSuccess( oneRow( "20261204" , "743.05" ) , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0030000" ) ).andRespond( withSuccess( oneRow( "20261203" , "1240" ) , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "731Y001/D/20261130/20261207/0000001" ) ).andRespond( withSuccess( oneRow( "20261204" , "1381.2" ) , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "817Y002/D/20261130/20261207/010200000" ) ).andRespond( withSuccess( oneRow( "20261204" , "2.985" ) , MediaType.APPLICATION_JSON ) );

        ecosService.collect();

    //  받은 5개는 모두 저장에 넘기고 ( 12월 3일 값도 새 값이면 저장 ) , 결과는 다 오지 않음
        verify( indicatorService ).save( eq( "ECOS" ) , eq( TIME ) , eq( false ) , eq( false ) , eq( false ) , anyList() );
        server.verify();
    }

    @Test
    @DisplayName ("긴 연휴 뒤 앞 거래일이 7일 전보다 앞이면 그날부터 받는다")
    void collectAfterLongHoliday(){
    //  12월 7일의 앞 거래일이 11월 27일이라고 하면 , 11월 30일이 아니라 11월 27일부터 받는다
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 11 , 27 ) );
        String[] paths = {
                "802Y001/D/20261127/20261207/0001000" ,
                "802Y001/D/20261127/20261207/0089000" ,
                "802Y001/D/20261127/20261207/0030000" ,
                "731Y001/D/20261127/20261207/0000001" ,
                "817Y002/D/20261127/20261207/010200000"
        };
        for( String path : paths ){
            server.expect( requestTo( URL + path ) ).andRespond( withSuccess( oneRow( "20261127" , "1" ) , MediaType.APPLICATION_JSON ) );
        }

        ecosService.collect();

        verify( indicatorService ).save( eq( "ECOS" ) , eq( TIME ) , eq( false ) , eq( true ) , eq( false ) , anyList() );
        server.verify();
    }

    @Test
    @DisplayName ("30분마다 다시 확인은 같은 7일치를 받고 , 저장에 다시 확인이라고 알린다")
    void recheck(){
        String[] paths = {
                "802Y001/D/20261130/20261207/0001000" ,
                "802Y001/D/20261130/20261207/0089000" ,
                "802Y001/D/20261130/20261207/0030000" ,
                "731Y001/D/20261130/20261207/0000001" ,
                "817Y002/D/20261130/20261207/010200000"
        };
        for( String path : paths ){
            server.expect( requestTo( URL + path ) ).andRespond( withSuccess( oneRow( "20261203" , "1" ) , MediaType.APPLICATION_JSON ) );
        }

        ecosService.recheck();

    //  앞 거래일 ( 12월 4일 ) 값은 아직 없음 ==>> 다 오지 않음 , 다시 확인
        verify( indicatorService ).save( eq( "ECOS" ) , eq( TIME ) , eq( false ) , eq( false ) , eq( true ) , anyList() );
        server.verify();
    }

    @Test
    @DisplayName ("세 번째 항목에서 500 이 오면 멈추고 , 받은 2개와 함께 실패로 저장 , 로그에 인증키 없음")
    void collectStopsOnError( CapturedOutput output ){
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0001000" ) ).andRespond( withSuccess( oneRow( "20261204" , "2617.85" ) , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0089000" ) ).andRespond( withSuccess( oneRow( "20261204" , "743.05" ) , MediaType.APPLICATION_JSON ) );
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0030000" ) ).andRespond( withServerError() );

        ecosService.collect();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass( List.class );
        verify( indicatorService ).save( eq( "ECOS" ) , eq( TIME ) , eq( true ) , eq( false ) , eq( false ) , captor.capture() );
        assertEquals( 2 , captor.getValue().size() );
        assertTrue( output.getAll().contains( "500" ) );
        assertFalse( output.getAll().contains( KEY ) );
        server.verify();
    }

    @Test
    @DisplayName ("시간 초과도 실패로 저장 , 로그에 인증키 없음")
    void collectTimeout( CapturedOutput output ){
        server.expect( requestTo( URL + "802Y001/D/20261130/20261207/0001000" ) ).andRespond( withException( new SocketTimeoutException( "Read timed out" ) ) );

        ecosService.collect();

        verify( indicatorService ).save( eq( "ECOS" ) , eq( TIME ) , eq( true ) , eq( false ) , eq( false ) , eq( List.of() ) );
        assertTrue( output.getAll().contains( "ResourceAccessException" ) );
        assertFalse( output.getAll().contains( KEY ) );
        server.verify();
    }

}
