package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.HolidayEntity;
import external.market.model.repository.HolidayRepository;
import external.market.service.HolidayService;
import external.market.service.TradeDayService;

//  휴장일 API 시험 ( DB 대신 mock 저장소 , 오늘 날짜도 mock 으로 정한다 )
class HolidayControllerTest {

    private final HolidayRepository holidayRepository = mock( HolidayRepository.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new HolidayController( new HolidayService( holidayRepository , tradeDayService ) ) ).build();

    @Test
    @DisplayName ("오늘 ( 한국 날짜 ) 부터 앞으로 올 휴장일을 날짜 순서대로 돌려준다")
    void findUpcoming() throws Exception {
    //  오늘은 2026-12-07
        LocalDate today = LocalDate.of( 2026 , 12 , 7 );
        when( tradeDayService.today() ).thenReturn( today );

    //  오늘 날짜로 물을 때만 두 줄을 준다 ( 다른 날짜로 물으면 mock 은 빈 목록 )
        when( holidayRepository.findByTradeDateGreaterThanEqualOrderByTradeDateAsc( today ) ).thenReturn( List.of(
                new HolidayEntity( LocalDate.of( 2026 , 12 , 25 ) , "성탄절" ) ,
                new HolidayEntity( LocalDate.of( 2026 , 12 , 31 ) , "연말 휴장일" ) ) );

        mockMvc.perform( get( "/api/staff/market/holidays" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].tradeDate" ).value( "2026-12-25" ) )
                .andExpect( jsonPath( "$[0].name" ).value( "성탄절" ) )
                .andExpect( jsonPath( "$[1].tradeDate" ).value( "2026-12-31" ) )
                .andExpect( jsonPath( "$[1].name" ).value( "연말 휴장일" ) );
    }

}
