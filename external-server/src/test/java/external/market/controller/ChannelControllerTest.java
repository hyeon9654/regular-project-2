package external.market.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.ChannelEntity;
import external.market.model.repository.ChannelRepository;
import external.market.model.repository.MessageRepository;
import external.market.service.ChannelService;
import external.market.service.AnalystService;

//  텔레그램 채널 API 시험 ( DB 대신 mock 저장소 , MockMvc 로 주소를 부른다 )
class ChannelControllerTest {

    private final ChannelRepository channelRepository = mock( ChannelRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final AnalystService analystService = mock( AnalystService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new ChannelController( new ChannelService( channelRepository , messageRepository ) , analystService ) ).build();

//  수집 켜고 끄기 요청 ( PUT )
    private ResultActions update( String json ) throws Exception {
        return mockMvc.perform( put( "/api/staff/market/channels" ).contentType( MediaType.APPLICATION_JSON ).content( json ) );
    }

//  채널 추가 요청 ( POST )
    private ResultActions add( String json ) throws Exception {
        return mockMvc.perform( post( "/api/staff/market/channels" ).contentType( MediaType.APPLICATION_JSON ).content( json ) );
    }

//  채널 삭제 요청 ( DELETE , 채널 번호는 주소 ? 뒤에 )
    private ResultActions remove( long channelId ) throws Exception {
        return mockMvc.perform( delete( "/api/staff/market/channels" ).param( "channelId" , String.valueOf( channelId ) ) );
    }

//  로그인한 직원은 시황에 초대된 관리자 ( 사용자 번호 1 ) , 초대 확인은 AnalystServiceTest 에서 따로 본다
    @BeforeEach
    void setUp(){
        when( analystService.findUserId() ).thenReturn( 1L );
        when( analystService.isAdmin() ).thenReturn( true );
    }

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

    @Test
    @DisplayName ("수집 여부를 바꾼다 ( 없는 채널이거나 바꿀 값이 없으면 false )")
    void updateActive() throws Exception {
        ChannelEntity channelH = ChannelEntity.builder().channelId( 8L ).handle( "[채널 H]" ).active( false ).build();
        when( channelRepository.findById( 8L ) ).thenReturn( Optional.of( channelH ) );
        when( channelRepository.findById( 99L ) ).thenReturn( Optional.empty() );

        update( "{ \"channelId\" : 8 , \"active\" : true }" ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );
        assertTrue( channelH.isActive() );

        update( "{ \"channelId\" : 99 , \"active\" : true }" ).andExpect( content().string( "false" ) );

    //  active 를 빼고 보내면 바꾸지 않는다 ( 켜졌던 채널이 그대로 켜져 있어야 한다 )
        update( "{ \"channelId\" : 8 }" ).andExpect( status().isOk() ).andExpect( content().string( "false" ) );
        assertTrue( channelH.isActive() );
    }

    @Test
    @DisplayName ("새 채널은 링크를 붙여 넣어도 채널주소만 , 수집하는 상태로 저장한다")
    void save() throws Exception {
    //  저장하면 DB 처럼 채널 번호 23 을 붙여 준다
        when( channelRepository.save( any( ChannelEntity.class ) ) ).thenAnswer( invocation -> {
            ChannelEntity channel = invocation.getArgument( 0 );
            ReflectionTestUtils.setField( channel , "channelId" , 23L );
            return channel;
        } );

        add( "{ \"handle\" : \"  https://t.me/s/channel_w/  \" }" ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );

        ArgumentCaptor<ChannelEntity> captor = ArgumentCaptor.forClass( ChannelEntity.class );
        verify( channelRepository ).save( captor.capture() );
        assertEquals( "channel_w" , captor.getValue().getHandle() );
        assertTrue( captor.getValue().isActive() );
    }

    @Test
    @DisplayName ("비었거나 , 주소 모양이 틀렸거나 , 이미 있는 주소는 저장하지 않는다")
    void saveRefused() throws Exception {
        when( channelRepository.existsByHandle( "channel_a" ) ).thenReturn( true );

        add( "{ \"handle\" : \"@channel_a\" }" ).andExpect( content().string( "false" ) );     // @ 를 떼면 이미 있는 주소
        add( "{ \"handle\" : \"[채널 W]\" }" ).andExpect( content().string( "false" ) );       // 영문 , 숫자 , 밑줄이 아님
        add( "{ \"handle\" : \"   \" }" ).andExpect( content().string( "false" ) );
        add( "{ }" ).andExpect( content().string( "false" ) );

        verify( channelRepository , never() ).save( any( ChannelEntity.class ) );
    }

    @Test
    @DisplayName ("모은 글이 없는 채널은 지운다")
    void deleteChannel() throws Exception {
        when( channelRepository.existsById( 23L ) ).thenReturn( true );
        when( messageRepository.existsByChannelId( 23L ) ).thenReturn( false );

        remove( 23L ).andExpect( status().isOk() ).andExpect( content().string( "true" ) );
        verify( channelRepository ).deleteById( 23L );
    }

    @Test
    @DisplayName ("없는 채널이거나 이미 글을 모은 채널은 지우지 않는다")
    void deleteRefused() throws Exception {
        when( channelRepository.existsById( 99L ) ).thenReturn( false );
        when( channelRepository.existsById( 1L ) ).thenReturn( true );
        when( messageRepository.existsByChannelId( 1L ) ).thenReturn( true );

        remove( 99L ).andExpect( content().string( "false" ) );
        remove( 1L ).andExpect( content().string( "false" ) );

        verify( channelRepository , never() ).deleteById( anyLong() );
    }

    @Test
    @DisplayName ("시황에 초대되지 않은 직원은 보기 · 켜고 끄기 · 추가 · 삭제 모두 403 ( DB 를 보지 않는다 )")
    void notInvited() throws Exception {
        when( analystService.findUserId() ).thenReturn( null );
        when( analystService.isAdmin() ).thenReturn( false );
        mockMvc.perform( get( "/api/staff/market/channels" ) ).andExpect( status().isForbidden() );
        update( "{ \"channelId\" : 1 , \"active\" : false }" ).andExpect( status().isForbidden() );
        add( "{ \"handle\" : \"newchannel\" }" ).andExpect( status().isForbidden() );
        remove( 1L ).andExpect( status().isForbidden() );
        verifyNoInteractions( channelRepository , messageRepository );
    }

    @Test
    @DisplayName ("관리자가 아닌 시황 사용자는 채널을 볼 수만 있고 켜고 끄기 · 추가 · 삭제는 403")
    void notAdmin() throws Exception {
        when( analystService.isAdmin() ).thenReturn( false );
        mockMvc.perform( get( "/api/staff/market/channels" ) ).andExpect( status().isOk() );
        update( "{ \"channelId\" : 1 , \"active\" : false }" ).andExpect( status().isForbidden() );
        add( "{ \"handle\" : \"newchannel\" }" ).andExpect( status().isForbidden() );
        remove( 1L ).andExpect( status().isForbidden() );
        verify( channelRepository ).findAllByOrderByChannelIdAsc();
        verifyNoMoreInteractions( channelRepository );
        verifyNoInteractions( messageRepository );
    }

}
