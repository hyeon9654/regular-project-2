package external.market;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import external.market.model.dto.ReplyDto;
import external.market.model.dto.RequestDto;
import external.market.service.MarketRequestService;

import io.lettuce.core.KeyValue;
import io.lettuce.core.RedisException;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/*
    서버3 시황 이 Redis 로 묻는 것에 답하는 일꾼 ( 12-14 /internal/market HTTP 주소를 Redis 로 옮김 )

    [1] 서버3 이 요청 줄 ai:market:requests 에 { id , type , body , deadline } 을 넣는다 ( LPUSH : 왼쪽에 넣기 )
    [2] 일꾼 3개가 줄에서 하나씩 꺼낸다 ( BRPOP : 오른쪽에서 꺼내기 = 먼저 온 요청부터 , 줄이 비어 있으면 5초까지 기다린다 )
    [3] MarketRequestService 가 할 일에 맞게 답 { status , body } 을 만든다
    [4] 답 자리 ai:market:reply:요청번호 에 넣는다 ( LPUSH ) ==>> 서버3 이 BLPOP 으로 기다렸다가 꺼낸다
        서버3 이 이미 기다리기를 그만뒀으면 아무도 꺼내지 않으므로 60초 뒤 저절로 지워지게 한다 ( EXPIRE )
    [5] 마감이 지난 요청 , 모양이 깨진 요청은 버린다 ( 서버3 은 기다리다 오류로 처리한다 )
    [6] 일꾼은 어떤 오류가 나도 끝나지 않고 1초 쉬고 다음 요청을 꺼낸다 ( 12-16 , 전에는 Redis 오류만 잡아서 다른 오류면 그 일꾼이 사라졌다 )
    원장 큐 ( external.queue.LedgerQueue ) 와 같은 모양이고 , 여기서는 서버1 이 답하는 쪽이다 ( 원장 큐에서는 서버2 가 답한다 )
    일꾼이 3개인 까닭 : Gemini 질문은 수십 초 걸려서 , 하나뿐이면 AI 도우미 질문이 이슈 묶기 질문 뒤에서 기다린다

    ApplicationRunner : 서버가 다 켜진 뒤 run( ) 을 한 번 부른다 ( ChannelDefaults 와 같음 )
    Thread : 따로 도는 실행 흐름 , setDaemon( true ) 이면 서버가 꺼질 때 함께 끝난다
    volatile : 여러 스레드가 함께 보는 값 , 한 스레드가 바꾸면 다른 스레드도 바로 바뀐 값을 본다
*/

@Slf4j
@Component
@RequiredArgsConstructor
public class MarketRequestWorker implements ApplicationRunner , DisposableBean {

//  요청 줄 , 답 자리 앞부분 ( 서버3 시황 server1_client.py 와 같아야 한다 )
    public static final String REQUEST_KEY = "ai:market:requests";
    public static final String REPLY_KEY = "ai:market:reply:";

    private static final int WORKERS = 3;               // 일꾼 수
    private static final long WAIT_SECONDS = 5;         // 줄이 비어 있을 때 한 번에 기다리는 시간
    private static final long REPLY_SECONDS = 60;       // 아무도 안 꺼낸 답이 남아 있는 시간

    private final MarketRedis marketRedis;
    private final MarketRequestService marketRequestService;
    private final JsonMapper jsonMapper;

//  일꾼이 계속 돌지 ( 서버가 꺼질 때 false )
    private volatile boolean running = true;


//  [1] 서버가 켜지면 일꾼 3개 시작 ( 시황 Redis 설정이 없으면 쉰다 )
    @Override
    public void run( ApplicationArguments args ){
        if( marketRedis.enabled() == false ){ return; }
        for( int i = 1 ; i <= WORKERS ; i++ ){
            Thread thread = new Thread( this::work , "market-request-" + i );
            thread.setDaemon( true );
            thread.start();
        }
        log.info( "서버3 시황 요청 일꾼 {}개 시작" , WORKERS );
    }


//  [2] 일꾼 하나가 하는 일 ( 꺼내기 ==>> 답 만들기 ==>> 답 넣기 를 서버가 꺼질 때까지 되풀이 )
//      시험에서 직접 부를 수 있게 private 을 빼 두었다 ( 같은 패키지에서만 부를 수 있다 )
    void work(){
        StatefulRedisConnection<String,String> connection = null;
        while( running ){
            try{
            //  1. 연결 ( 처음이거나 끊겼으면 새로 )
                if( connection == null || connection.isOpen() == false ){ connection = marketRedis.connect(); }
                RedisCommands<String,String> redis = connection.sync();

            //  2. 요청 꺼내기 ( 5초 안에 없으면 null ==>> 다시 기다린다 )
                KeyValue<String,String> popped = redis.brpop( WAIT_SECONDS , REQUEST_KEY );
                if( popped == null ){ continue; }

            //  3. 요청 읽기 ( 깨졌거나 마감이 지났으면 버린다 )
                RequestDto requestDto = read( popped.getValue() , System.currentTimeMillis() );
                if( requestDto == null ){ continue; }

            //  4. 답 만들기 , 답 자리에 넣고 60초 뒤 저절로 지워지게
                ReplyDto replyDto = marketRequestService.handle( requestDto );
                String key = REPLY_KEY + requestDto.getId();
                redis.lpush( key , jsonMapper.writeValueAsString( replyDto ) );
                redis.expire( key , REPLY_SECONDS );

            }catch( RedisException e ){
            //  5. Redis 가 꺼졌거나 연결이 끊김 ==>> 1초 쉬고 다시 ( 쉬지 않으면 오류 로그가 쏟아진다 )
                if( running ){
                    log.warn( "시황 Redis 연결 오류 {}" , e.getClass().getSimpleName() );
                    pause( 1000 );
                }
            }catch( RuntimeException e ){
            //  6. 그 밖의 오류 ( 답을 JSON 글자로 바꾸다 난 오류 같은 것 ) ==>> 잡지 않으면 while 을 빠져나가 이 일꾼이 사라진다
            //     로그를 남기고 1초 쉬고 다음 요청으로 , 그 요청은 서버3 이 기다리다 오류로 처리한다
            //     ( RedisException 도 RuntimeException 의 한 종류라서 위에서 먼저 잡고 , 나머지만 여기로 온다 )
                if( running ){
                    log.warn( "시황 요청 처리 오류 {}" , e.getClass().getSimpleName() );
                    pause( 1000 );
                }
            }
        }
        if( connection != null ){ connection.close(); }
    }


//  [3] 요청 글자 ==>> RequestDto ( 모양이 깨졌거나 , 번호가 없거나 , 마감이 지났으면 null )
//      now : 지금 시각 ( 밀리초 , 시험에서 정해 줄 수 있게 받는다 )
    public RequestDto read( String raw , long now ){
        RequestDto requestDto;
        try{
            requestDto = jsonMapper.readValue( raw , RequestDto.class );
        }catch( JacksonException e ){
            log.warn( "서버3 시황 요청 모양이 깨짐" );
            return null;
        }
        if( requestDto == null || requestDto.getId() == null || requestDto.getId().isBlank() ){ return null; }
        if( requestDto.getDeadline() != null && requestDto.getDeadline() < now ){ return null; }
        return requestDto;
    }


//  잠깐 쉬기 ( 서버가 꺼지는 중이면 바로 깬다 )
    private void pause( long millis ){
        try{ Thread.sleep( millis ); }
        catch( InterruptedException e ){ Thread.currentThread().interrupt(); }
    }


//  [4] 서버가 꺼질 때 일꾼 멈추기 ( 기다리던 BRPOP 은 길어야 5초 뒤 끝난다 )
    @Override
    public void destroy(){
        running = false;
    }

}
