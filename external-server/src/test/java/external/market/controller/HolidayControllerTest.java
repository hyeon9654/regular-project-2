package external.market.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.HolidayEntity;
import external.market.model.repository.HolidayRepository;
import external.market.service.HolidayService;
import external.market.service.TradeDayService;
import external.market.service.AnalystService;

//  휴장일 API 시험 ( DB 대신 mock 저장소 , 오늘 날짜도 mock 으로 정한다 )
class HolidayControllerTest {

    private final HolidayRepository holidayRepository = mock( HolidayRepository.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final AnalystService analystService = mock( AnalystService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new HolidayController( new HolidayService( holidayRepository , tradeDayService ) , analystService ) ).build();

//  휴장일 추가 요청 ( POST )
    private ResultActions add( String json ) throws Exception {
        return mockMvc.perform( post( "/api/staff/market/holidays" ).contentType( MediaType.APPLICATION_JSON ).content( json ) );
    }

//  휴장일 삭제 요청 ( DELETE , 날짜는 주소 ? 뒤에 )
    private ResultActions remove( String tradeDate ) throws Exception {
        return mockMvc.perform( delete( "/api/staff/market/holidays" ).param( "tradeDate" , tradeDate ) );
    }

//  로그인한 직원은 시황에 초대된 관리자 ( 사용자 번호 1 ) , 초대 확인은 AnalystServiceTest 에서 따로 본다
    @BeforeEach
    void setUp(){
        when( analystService.findUserId() ).thenReturn( 1L );
        when( analystService.isAdmin() ).thenReturn( true );
    }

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

    @Test
    @DisplayName ("휴장일을 사유의 앞뒤 빈칸을 빼고 저장한다")
    void save() throws Exception {
        add( "{ \"tradeDate\" : \"2027-01-01\" , \"name\" : \" 신정 \" }" ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

        ArgumentCaptor<HolidayEntity> captor = ArgumentCaptor.forClass( HolidayEntity.class );
        verify( holidayRepository ).save( captor.capture() );
        assertEquals( LocalDate.of( 2027 , 1 , 1 ) , captor.getValue().getTradeDate() );
        assertEquals( "신정" , captor.getValue().getName() );
    }

    @Test
    @DisplayName ("이미 있는 날짜 , 빈 사유 , 날짜 없음은 저장하지 않는다")
    void saveRefused() throws Exception {
        when( holidayRepository.existsById( LocalDate.of( 2026 , 12 , 25 ) ) ).thenReturn( true );

        add( "{ \"tradeDate\" : \"2026-12-25\" , \"name\" : \"성탄절\" }" ).andExpect( content().string( "false" ) );
        add( "{ \"tradeDate\" : \"2026-12-30\" , \"name\" : \"  \" }" ).andExpect( content().string( "false" ) );
        add( "{ \"name\" : \"연말\" }" ).andExpect( content().string( "false" ) );

        verify( holidayRepository , never() ).save( any( HolidayEntity.class ) );
    }

    @Test
    @DisplayName ("날짜 모양이 틀리면 ( 12.31 ) 400 으로 돌려보내고 저장하지 않는다")
    void badDate() throws Exception {
        add( "{ \"tradeDate\" : \"12.31\" , \"name\" : \"연말 휴장일\" }" ).andExpect( status().isBadRequest() );

        verify( holidayRepository , never() ).save( any( HolidayEntity.class ) );
    }

    @Test
    @DisplayName ("잘못 넣은 휴장일을 지운다 ( 오늘 날짜도 지울 수 있다 )")
    void deleteHoliday() throws Exception {
    //  오늘은 2026-12-08
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 8 ) );
        when( holidayRepository.existsById( LocalDate.of( 2027 , 1 , 1 ) ) ).thenReturn( true );
        when( holidayRepository.existsById( LocalDate.of( 2026 , 12 , 8 ) ) ).thenReturn( true );

        remove( "2027-01-01" ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );
        remove( "2026-12-08" ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

        verify( holidayRepository ).deleteById( LocalDate.of( 2027 , 1 , 1 ) );
        verify( holidayRepository ).deleteById( LocalDate.of( 2026 , 12 , 8 ) );
    }

    @Test
    @DisplayName ("휴장일이 아닌 날짜 , 지난 휴장일은 지우지 않는다")
    void deleteRefused() throws Exception {
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 8 ) );
    //  12월 1일은 휴장일로 들어 있지만 이미 지난 날짜
        when( holidayRepository.existsById( LocalDate.of( 2026 , 12 , 1 ) ) ).thenReturn( true );

        remove( "2026-12-30" ).andExpect( content().string( "false" ) );
        remove( "2026-12-01" ).andExpect( content().string( "false" ) );

        verify( holidayRepository , never() ).deleteById( any( LocalDate.class ) );
    }

    @Test
    @DisplayName ("날짜 모양이 틀리거나 ( 12.31 ) 날짜가 없으면 400 으로 돌려보내고 지우지 않는다")
    void deleteBadDate() throws Exception {
        remove( "12.31" ).andExpect( status().isBadRequest() );
        mockMvc.perform( delete( "/api/staff/market/holidays" ) ).andExpect( status().isBadRequest() );

        verify( holidayRepository , never() ).deleteById( any( LocalDate.class ) );
    }

    @Test
    @DisplayName ("시황에 초대되지 않은 직원은 보기 · 추가 · 삭제 모두 403 ( DB 를 보지 않는다 )")
    void notInvited() throws Exception {
        when( analystService.findUserId() ).thenReturn( null );
        when( analystService.isAdmin() ).thenReturn( false );
        mockMvc.perform( get( "/api/staff/market/holidays" ) ).andExpect( status().isForbidden() );
        add( "{ \"tradeDate\" : \"2026-12-31\" , \"name\" : \"연말 휴장일\" }" ).andExpect( status().isForbidden() );
        remove( "2026-12-31" ).andExpect( status().isForbidden() );
        verifyNoInteractions( holidayRepository , tradeDayService );
    }

    @Test
    @DisplayName ("관리자가 아닌 시황 사용자는 휴장일을 볼 수만 있고 추가 · 삭제는 403")
    void notAdmin() throws Exception {
        when( analystService.isAdmin() ).thenReturn( false );
        when( tradeDayService.today() ).thenReturn( LocalDate.of( 2026 , 12 , 7 ) );
        mockMvc.perform( get( "/api/staff/market/holidays" ) ).andExpect( status().isOk() );
        add( "{ \"tradeDate\" : \"2026-12-31\" , \"name\" : \"연말 휴장일\" }" ).andExpect( status().isForbidden() );
        remove( "2026-12-31" ).andExpect( status().isForbidden() );
        verify( holidayRepository ).findByTradeDateGreaterThanEqualOrderByTradeDateAsc( LocalDate.of( 2026 , 12 , 7 ) );
        verifyNoMoreInteractions( holidayRepository );
    }

}
