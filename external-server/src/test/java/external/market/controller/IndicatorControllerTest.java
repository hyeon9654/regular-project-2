package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.IndicatorEntity;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.RunRepository;
import external.market.service.IndicatorService;
import external.market.service.AnalystService;

/*
    시장 값 API 시험 ( DB 대신 mock )
    MockMvc : 서버를 켜지 않고 컨트롤러 주소에 가짜 요청을 보내 , 돌아온 JSON 을 확인한다
*/

class IndicatorControllerTest {

    private final RunRepository runRepository = mock( RunRepository.class );
    private final IndicatorRepository indicatorRepository = mock( IndicatorRepository.class );
    private final AnalystService analystService = mock( AnalystService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
            new IndicatorController( new IndicatorService( runRepository , indicatorRepository ) , analystService ) ).build();

    private final LocalDate friday = LocalDate.of( 2026 , 12 , 4 );
    private final LocalDate monday = LocalDate.of( 2026 , 12 , 7 );
    private final LocalDate tuesday = LocalDate.of( 2026 , 12 , 8 );

//  DB 에 있는 값 한 줄
    private IndicatorEntity value( String code , LocalDate tradeDate , String value , String source ){
        return IndicatorEntity.builder().indicatorId( 1L ).runId( 1L ).code( code ).tradeDate( tradeDate ).value( new BigDecimal( value ) ).source( source ).build();
    }

//  로그인한 직원은 시황에 초대된 관리자 ( 사용자 번호 1 ) , 초대 확인은 AnalystServiceTest 에서 따로 본다
    @BeforeEach
    void setUp(){
        when( analystService.findUserId() ).thenReturn( 1L );
        when( analystService.isAdmin() ).thenReturn( true );
    }

    @Test
    @DisplayName ("ECOS 는 항목마다 최근 2개를 화면 칸 순서로 , KRX 는 가장 최근 하루치 업종 값을 등락률이 높은 순서로 돌려준다")
    void findRecent() throws Exception {
    //  1. ECOS : 원/달러는 그날 ( 8일 ) 값이 먼저 와서 다른 항목보다 하루 늦고 , 외국인은 1개뿐이고 , 국고채는 아직 없다
        when( indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( "KOSPI" ) ).thenReturn( List.of(
                value( "KOSPI" , monday , "5223.94" , "ECOS" ) , value( "KOSPI" , friday , "5241.55" , "ECOS" ) ) );
        when( indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( "KOSDAQ" ) ).thenReturn( List.of(
                value( "KOSDAQ" , monday , "707.27" , "ECOS" ) , value( "KOSDAQ" , friday , "711.39" , "ECOS" ) ) );
        when( indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( "FRGN_NET" ) ).thenReturn( List.of(
                value( "FRGN_NET" , monday , "-5848" , "ECOS" ) ) );
        when( indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( "USDKRW" ) ).thenReturn( List.of(
                value( "USDKRW" , tuesday , "1315.2" , "ECOS" ) , value( "USDKRW" , monday , "1317.3" , "ECOS" ) ) );
        when( indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( "KTB3Y" ) ).thenReturn( List.of() );
    //  2. KRX : 업종 값이 가장 최근에 온 날은 7일
        when( indicatorRepository.findTopBySourceOrderByTradeDateDesc( "KRX" ) ).thenReturn( Optional.of( value( "업종:화학" , monday , "-1.52" , "KRX" ) ) );
        when( indicatorRepository.findBySourceAndTradeDateOrderByValueDesc( "KRX" , monday ) ).thenReturn( List.of(
                value( "업종:전기전자" , monday , "4.16" , "KRX" ) , value( "업종:화학" , monday , "-1.52" , "KRX" ) ) );

    //  3. ECOS 7줄 ( 코스피 2 , 코스닥 2 , 외국인 1 , 원/달러 2 ) 다음에 KRX 2줄
        mockMvc.perform( get( "/api/staff/market/indicators" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 9 ) )
                .andExpect( jsonPath( "$[0].code" ).value( "KOSPI" ) )
                .andExpect( jsonPath( "$[0].tradeDate" ).value( "2026-12-07" ) )
                .andExpect( jsonPath( "$[0].value" ).value( 5223.94 ) )
                .andExpect( jsonPath( "$[0].source" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[1].tradeDate" ).value( "2026-12-04" ) )
                .andExpect( jsonPath( "$[2].code" ).value( "KOSDAQ" ) )
                .andExpect( jsonPath( "$[4].code" ).value( "FRGN_NET" ) )
                .andExpect( jsonPath( "$[4].value" ).value( -5848 ) )
                .andExpect( jsonPath( "$[5].code" ).value( "USDKRW" ) )
                .andExpect( jsonPath( "$[5].tradeDate" ).value( "2026-12-08" ) )
                .andExpect( jsonPath( "$[7].code" ).value( "업종:전기전자" ) )
                .andExpect( jsonPath( "$[7].value" ).value( 4.16 ) )
                .andExpect( jsonPath( "$[7].source" ).value( "KRX" ) )
                .andExpect( jsonPath( "$[8].code" ).value( "업종:화학" ) );
    }

    @Test
    @DisplayName ("KRX 값이 하나도 없으면 ECOS 값만 돌려주고 업종 값은 찾지 않는다")
    void findRecentWithoutKrx() throws Exception {
    //  코스피만 1개 있고 나머지 항목은 없다 ( mock 은 따로 정하지 않은 목록을 빈 목록으로 돌려준다 )
        when( indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( "KOSPI" ) ).thenReturn( List.of( value( "KOSPI" , monday , "5223.94" , "ECOS" ) ) );
        when( indicatorRepository.findTopBySourceOrderByTradeDateDesc( "KRX" ) ).thenReturn( Optional.empty() );

        mockMvc.perform( get( "/api/staff/market/indicators" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 1 ) )
                .andExpect( jsonPath( "$[0].code" ).value( "KOSPI" ) );
        verify( indicatorRepository , never() ).findBySourceAndTradeDateOrderByValueDesc( anyString() , any( LocalDate.class ) );
    }

    @Test
    @DisplayName ("시황에 초대되지 않은 직원은 403 ( DB 를 보지 않는다 )")
    void notInvited() throws Exception {
        when( analystService.findUserId() ).thenReturn( null );
        mockMvc.perform( get( "/api/staff/market/indicators" ) ).andExpect( status().isForbidden() );
        verifyNoInteractions( runRepository , indicatorRepository );
    }

}
