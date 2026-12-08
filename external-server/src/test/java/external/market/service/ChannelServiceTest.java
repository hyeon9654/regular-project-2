package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import external.market.model.entity.ChannelEntity;
import external.market.model.repository.ChannelRepository;
import external.market.model.repository.MessageRepository;

/*
    기본 채널 넣기 시험 ( DB 대신 mock 저장소 )
    조회 , 켜고 끄기 , 추가 , 삭제는 ChannelControllerTest 에서 본다
*/

class ChannelServiceTest {

    private final ChannelRepository channelRepository = mock( ChannelRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final ChannelService channelService = new ChannelService( channelRepository , messageRepository );

    @Test
    @DisplayName ("기본 채널이 한 곳도 없으면 넣고 , 모양이 틀렸거나 이미 있는 주소는 건너뛴다")
    void saveDefaults(){
        List<String> handles = List.of( "channel_a" , "channel_b" , "[채널 C]" );
        when( channelRepository.existsByHandleIn( handles ) ).thenReturn( false );
        when( channelRepository.existsByHandle( "channel_b" ) ).thenReturn( true );
    //  저장하면 DB 처럼 채널 번호를 붙여 준다
        when( channelRepository.save( any( ChannelEntity.class ) ) ).thenAnswer( invocation -> {
            ChannelEntity channel = invocation.getArgument( 0 );
            ReflectionTestUtils.setField( channel , "channelId" , 1L );
            return channel;
        } );

        int count = channelService.saveDefaults( handles );

        assertEquals( 1 , count );
        verify( channelRepository , times( 1 ) ).save( any( ChannelEntity.class ) );
    }

    @Test
    @DisplayName ("기본 채널이 한 곳이라도 있으면 넣지 않는다 ( 지운 기본 채널이 서버를 다시 켤 때 되살아나지 않게 )")
    void saveDefaultsSkipped(){
        List<String> handles = List.of( "channel_a" , "channel_b" );
        when( channelRepository.existsByHandleIn( handles ) ).thenReturn( true );

        assertEquals( 0 , channelService.saveDefaults( handles ) );
        verify( channelRepository , never() ).save( any( ChannelEntity.class ) );
    }

}
