package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.dto.AnalystDto;
import external.market.service.AnalystService;

//  나의 시황 초대 여부 API 시험 ( 12-22 , 초대 확인은 AnalystServiceTest 에서 따로 본다 )
class AnalystControllerTest {

    private final AnalystService analystService = mock( AnalystService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new AnalystController( analystService ) ).build();

    @Test
    @DisplayName ("초대된 직원은 시황 사용자 번호와 권한")
    void invited() throws Exception {
        when( analystService.findMe() ).thenReturn( AnalystDto.builder().userId( 1L ).role( "관리자" ).build() );

        mockMvc.perform( get( "/api/staff/market/me" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.userId" ).value( 1 ) )
                .andExpect( jsonPath( "$.role" ).value( "관리자" ) );
    }

    @Test
    @DisplayName ("초대되지 않은 직원은 403 과 초대를 부탁할 시황 관리자 이름 ( 사용자 번호 , 권한은 없음 )")
    void notInvited() throws Exception {
        when( analystService.findMe() ).thenReturn( null );
        when( analystService.findAdminNames() ).thenReturn( List.of( "테스트 직원 1 ( TEST-001 )" ) );

        mockMvc.perform( get( "/api/staff/market/me" ) )
                .andExpect( status().isForbidden() )
                .andExpect( jsonPath( "$.admins[0]" ).value( "테스트 직원 1 ( TEST-001 )" ) )
                .andExpect( jsonPath( "$.userId" ).doesNotExist() )
                .andExpect( jsonPath( "$.role" ).doesNotExist() );
    }

}
