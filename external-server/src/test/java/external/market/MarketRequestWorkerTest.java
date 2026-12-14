package external.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import external.market.model.dto.RequestDto;
import external.market.service.MarketRequestService;
import tools.jackson.databind.json.JsonMapper;

/*
    서버3 시황 요청 읽기 시험 ( 깨진 요청 , 마감이 지난 요청은 버린다 )
    Redis 에서 꺼내고 답을 넣는 부분은 로컬 Redis 로 직접 확인한다 ( 시험에는 Redis 가 없다 )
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
}
