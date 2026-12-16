package external.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import external.market.model.dto.ReplyDto;
import external.market.model.dto.RequestDto;
import external.market.service.MarketRequestService;
import io.lettuce.core.KeyValue;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import tools.jackson.databind.json.JsonMapper;

/*
    서버3 시황 요청 읽기 시험 ( 깨진 요청 , 마감이 지난 요청은 버린다 )
    Redis 에서 꺼내고 답을 넣는 부분은 로컬 Redis 로 직접 확인한다 ( 시험에는 Redis 가 없다 )
    12-16 일꾼이 Redis 가 아닌 오류에도 끝나지 않는지 가짜 연결 ( mock ) 로 시험한다
*/

class MarketRequestWorkerTest {

    private static final long NOW = 1_800_000_000_000L;     // 지금 시각 ( 밀리초 )

    private final MarketRequestWorker marketRequestWorker = new MarketRequestWorker( mock( MarketRedis.class ) ,
            mock( MarketRequestService.class ) , JsonMapper.builder().build() );

    @Test
    @DisplayName ("요청을 읽어 번호 , 할 일 , 내용 , 마감을 꺼낸다")
    void read(){
        RequestDto requestDto = marketRequestWorker.read(
                "{\"id\":\"a1\",\"type\":\"messages\",\"body\":\"{\\\"scheduledFor\\\":\\\"2026-12-09T07:05:00\\\"}\",\"deadline\":" + ( NOW + 30000 ) + "}" , NOW );

        assertEquals( "a1" , requestDto.getId() );
        assertEquals( "messages" , requestDto.getType() );
        assertEquals( "{\"scheduledFor\":\"2026-12-09T07:05:00\"}" , requestDto.getBody() );
        assertEquals( NOW + 30000 , requestDto.getDeadline() );
    }

    @Test
    @DisplayName ("모양이 깨졌거나 번호가 없거나 마감이 지났으면 버린다 ( null )")
    void drop(){
        assertNull( marketRequestWorker.read( "{ 깨짐" , NOW ) );
        assertNull( marketRequestWorker.read( "{\"type\":\"messages\"}" , NOW ) );
        assertNull( marketRequestWorker.read( "{\"id\":\" \",\"type\":\"messages\"}" , NOW ) );
        assertNull( marketRequestWorker.read( "{\"id\":\"a1\",\"type\":\"messages\",\"deadline\":" + ( NOW - 1 ) + "}" , NOW ) );
        assertNotNull( marketRequestWorker.read( "{\"id\":\"a1\",\"type\":\"messages\"}" , NOW ) );
    }

    @Test
    @DisplayName ("Redis 가 아닌 오류가 나도 일꾼은 끝나지 않고 다음 요청에 답한다")
    @SuppressWarnings ("unchecked")
    void keepsWorking(){
    //  1. 가짜 연결 ( 첫 번째 꺼내기는 오류 , 두 번째는 요청 하나 , 세 번째는 일꾼을 멈춘다 )
        MarketRedis marketRedis = mock( MarketRedis.class );
        StatefulRedisConnection<String,String> connection = mock( StatefulRedisConnection.class );
        RedisCommands<String,String> redis = mock( RedisCommands.class );
        MarketRequestService marketRequestService = mock( MarketRequestService.class );
        MarketRequestWorker worker = new MarketRequestWorker( marketRedis , marketRequestService , JsonMapper.builder().build() );

        when( marketRedis.connect() ).thenReturn( connection );
        when( connection.isOpen() ).thenReturn( true );
        when( connection.sync() ).thenReturn( redis );
        when( redis.brpop( 5L , MarketRequestWorker.REQUEST_KEY ) )
                .thenThrow( new IllegalStateException( "시험 오류" ) )
                .thenReturn( KeyValue.just( MarketRequestWorker.REQUEST_KEY , "{\"id\":\"a1\",\"type\":\"indicators\"}" ) )
                .thenAnswer( invocation -> { worker.destroy(); return null; } );
        when( marketRequestService.handle( any( RequestDto.class ) ) ).thenReturn( ReplyDto.builder().status( 200 ).body( "[]" ).build() );

    //  2. 일꾼 실행 ( 전에는 첫 번째 오류에서 work( ) 밖으로 오류가 나가 일꾼이 끝났다 )
        assertDoesNotThrow( () -> worker.work() );

    //  3. 두 번째 요청의 답을 답 자리에 넣고 60초 뒤 지워지게 , 멈춘 뒤 연결을 닫는다
        verify( redis ).lpush( eq( "ai:market:reply:a1" ) , argThat( ( String value ) -> value.contains( "\"status\":200" ) ) );
        verify( redis ).expire( "ai:market:reply:a1" , 60L );
        verify( connection ).close();
    }
}
