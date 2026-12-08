package external.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.HashSet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import external.market.service.ChannelService;

//  기본 텔레그램 채널 넣기 시험 ( ChannelService 대신 mock )
class ChannelDefaultsTest {

    private final ChannelService channelService = mock( ChannelService.class );
    private final ChannelDefaults channelDefaults = new ChannelDefaults( channelService );

    @Test
    @DisplayName ("기본 채널 22곳은 겹치지 않고 , 모두 채널 추가 규칙 ( 영문 , 숫자 , 밑줄 ) 에 맞는다")
    void handles(){
        assertEquals( 22 , ChannelDefaults.HANDLES.size() );
        assertEquals( 22 , new HashSet<>( ChannelDefaults.HANDLES ).size() );
        for( String handle : ChannelDefaults.HANDLES ){
            assertTrue( handle.matches( "[A-Za-z0-9_]+" ) , handle );
        }
    }

    @Test
    @DisplayName ("서버를 켤 때 기본 채널 넣기를 부르고 , 시황 표가 없어 실패해도 서버를 멈추지 않는다")
    void run(){
        channelDefaults.run( null );
        verify( channelService ).saveDefaults( ChannelDefaults.HANDLES );

        when( channelService.saveDefaults( anyList() ) ).thenThrow( new RuntimeException( "relation \"market.channel\" does not exist" ) );
        assertDoesNotThrow( () -> { channelDefaults.run( null ); } );
    }

}
