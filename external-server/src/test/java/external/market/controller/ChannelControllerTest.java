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

import external.market.model.entity.ChannelEntity;
import external.market.model.repository.ChannelRepository;
import external.market.service.ChannelService;

//  텔레그램 채널 API 시험 ( DB 대신 mock 저장소 , MockMvc 로 주소를 부른다 )
class ChannelControllerTest {

    private final ChannelRepository channelRepository = mock( ChannelRepository.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new ChannelController( new ChannelService( channelRepository ) ) ).build();

    @Test
    @DisplayName ("채널을 번호 순서대로 , 수집 여부와 함께 돌려준다")
    void findAll() throws Exception {
        when( channelRepository.findAllByOrderByChannelIdAsc() ).thenReturn( List.of(
                ChannelEntity.builder().channelId( 1L ).handle( "[채널 A]" ).active( true ).build() ,
                ChannelEntity.builder().channelId( 2L ).handle( "[채널 B]" ).active( false ).build() ) );

        mockMvc.perform( get( "/api/staff/market/channels" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].channelId" ).value( 1 ) )
                .andExpect( jsonPath( "$[0].handle" ).value( "[채널 A]" ) )
                .andExpect( jsonPath( "$[0].active" ).value( true ) )
                .andExpect( jsonPath( "$[1].handle" ).value( "[채널 B]" ) )
                .andExpect( jsonPath( "$[1].active" ).value( false ) );
    }

}
