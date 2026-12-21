package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import external.market.model.dto.IndicatorDto;

/*
    KRX 수집 시험 ( 실제 KRX 에 보내지 않는다 , 가짜 서버는 EcosServiceTest 설명 참고 )
*/

class KrxServiceTest {

    private static final String KEY = "test-krx-key";
    private static final String URL = "https://data-dbg.krx.co.kr/svc/apis/idx/kospi_dd_trd?basDd=";
    private static final LocalDateTime TIME = LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 );

    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final IndicatorService indicatorService = mock( IndicatorService.class );

    private MockRestServiceServer server;
    private KrxService krxService;

    @BeforeEach
    void setUp(){
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo( builder ).build();

        krxService = new KrxService( builder.build() , tradeDayService , indicatorService );
        ReflectionTestUtils.setField( krxService , "apiKey" , KEY );

        when( tradeDayService.scheduledMinute() ).thenReturn( TIME );
    }

    @Test
    @DisplayName ("인증키는 머리글로 보내고 , 54개 지수 중 업종만 골라 '업종:이름' 으로 저장에 넘긴다")
    void collectSectors(){
        server.expect( requestTo( URL + "20261204" ) )
              .andExpect( header( "AUTH_KEY" , KEY ) )
              .andRespond( withSuccess( """
                      {"OutBlock_1":[
                        {"BAS_DD":"20261204","IDX_CLSS":"KOSPI","IDX_NM":"코스피","FLUC_RT":"0.52"},
                        {"BAS_DD":"20261204","IDX_CLSS":"KOSPI","IDX_NM":"코스피 200","FLUC_RT":"0.61"},
                        {"BAS_DD":"20261204","IDX_CLSS":"KOSPI","IDX_NM":"전기전자","FLUC_RT":"1.42"},
                        {"BAS_DD":"20261204","IDX_CLSS":"KOSPI","IDX_NM":"금융","FLUC_RT":"-0.35"},
                        {"BAS_DD":"20261204","IDX_CLSS":"KOSPI","IDX_NM":"IT 서비스","FLUC_RT":"2.10"}]}
                      """ , MediaType.APPLICATION_JSON ) );

        krxService.collect( LocalDate.of( 2026 , 12 , 4 ) );

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass( List.class );
        verify( indicatorService ).save( eq( "KRX" ) , eq( TIME ) , eq( false ) , eq( true ) , eq( false ) , captor.capture() );
        List<IndicatorDto> dtoList = captor.getValue();
        assertEquals( 3 , dtoList.size() );
        assertEquals( "업종:전기전자" , dtoList.get( 0 ).getCode() );
        assertEquals( new BigDecimal( "-0.35" ) , dtoList.get( 1 ).getValue() );
        assertEquals( "업종:IT 서비스" , dtoList.get( 2 ).getCode() );
        assertEquals( LocalDate.of( 2026 , 12 , 4 ) , dtoList.get( 2 ).getTradeDate() );
        assertEquals( "KRX" , dtoList.get( 2 ).getSource() );
        server.verify();
    }

    @Test
    @DisplayName ("예약 수집은 앞 거래일을 받는다 ( 월요일 ==>> 금요일 )")
    void collectPreviousTradeDay(){
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );
        server.expect( requestTo( URL + "20261204" ) ).andRespond( withSuccess( "{\"OutBlock_1\":[]}" , MediaType.APPLICATION_JSON ) );

        krxService.collect();

    //  빈 목록은 오류가 아니라 , 그날 값이 아직 다 오지 않은 것 ( 자료 없음은 IndicatorService 가 정한다 )
        verify( indicatorService ).save( eq( "KRX" ) , eq( TIME ) , eq( false ) , eq( false ) , eq( false ) , eq( List.of() ) );
        server.verify();
    }

    @Test
    @DisplayName ("30분마다 다시 확인은 받으려던 날을 다시 받고 , 저장에 다시 확인이라고 알린다")
    void recheck(){
        server.expect( requestTo( URL + "20261204" ) ).andRespond( withSuccess( "{\"OutBlock_1\":[]}" , MediaType.APPLICATION_JSON ) );

        krxService.recheck( LocalDate.of( 2026 , 12 , 4 ) );

        verify( indicatorService ).save( eq( "KRX" ) , eq( TIME ) , eq( false ) , eq( false ) , eq( true ) , eq( List.of() ) );
        server.verify();
    }

    @Test
    @DisplayName ("401 ( 키 오류 ) 이면 실패로 저장")
    void collectUnauthorized(){
        server.expect( requestTo( URL + "20261204" ) ).andRespond( withStatus( HttpStatus.UNAUTHORIZED ) );

        krxService.collect( LocalDate.of( 2026 , 12 , 4 ) );

        verify( indicatorService ).save( eq( "KRX" ) , eq( TIME ) , eq( true ) , eq( false ) , eq( false ) , eq( List.of() ) );
        server.verify();
    }

    @Test
    @DisplayName ("업종 이름 24개는 파이썬 목록과 같다")
    void sectors(){
        assertEquals( 24 , KrxService.SECTORS.size() );
        assertTrue( KrxService.SECTORS.contains( "음식료·담배" ) );
        assertTrue( KrxService.SECTORS.contains( "IT 서비스" ) );
    }

}
