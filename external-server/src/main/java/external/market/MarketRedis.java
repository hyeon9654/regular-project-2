package external.market;

import java.time.Duration;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;

/*
    시황 Redis 연결 ( 12-14 서버3 담당자가 서버1 ↔ 서버3 연결을 Redis 로 정함 )

    [1] 서버3 담당자의 AI 작업 큐 ( external.ai.AiJobs ) 와 같은 Redis 를 쓴다 ( 설정 ai.jobs.redis.url , 원장 큐 Redis 와 따로 )
        주소 모양 검사 ( 다른 컴퓨터면 rediss:// , 내 컴퓨터만 redis:// ) 는 AiJobs 가 서버를 켤 때 한다 ==>> 틀리면 서버가 켜지지 않는다
        설정이 비어 있으면 시황 Redis 일 ( 이슈 묶기 , AI 피드백 , AI 도우미 , 서버3 요청에 답하기 ) 을 모두 쉰다
    [2] 작업 부탁 ( submit ) 과 읽기 ( read ) 는 AiJobs 를 그대로 쓰고 , 여기에는 시황에만 필요한 것을 둔다
        connect( ) : 새 연결 ( 서버3 요청에 답하는 일꾼마다 하나 , BRPOP 은 기다리는 동안 연결을 붙잡아서 함께 쓸 수 없다 )
        finish( )  : 끝난 작업 지우기 ( 결과를 DB 에 저장한 뒤 , AI 도우미 답을 받은 뒤 , 오래 멈춘 작업을 실패로 남긴 뒤 )
    [3] Lettuce : 스프링이 Redis 를 부를 때 쓰는 라이브러리
        원장 큐 ( LedgerQueue ) 는 스프링 설정 ( spring.data.redis.* ) 으로 만든 StringRedisTemplate 를 쓰지만 ,
        이 Redis 는 두 번째 Redis 라서 AiJobs 처럼 주소로 직접 연결한다 ( RedisClient , StatefulRedisConnection )
    [4] DisposableBean : 서버가 꺼질 때 destroy( ) 를 불러 준다 ==>> 연결을 닫는다
*/

@Component
public class MarketRedis implements DisposableBean {

//  작업 키 앞부분 ( AiJobs 와 같음 ) : ai:jobs:종류:job:번호 ( Hash ) , ai:jobs:종류:ready ( List )
    private static final String PREFIX = "ai:jobs:";

//  끝난 작업 지우기 ( Lua : Redis 안에서 한 번에 실행되는 짧은 프로그램 , 중간에 다른 명령이 끼어들지 못한다 )
//  1. 작업의 보낸 값이 내가 아는 값과 다르면 ( 그사이 새 작업이 들어왔으면 ) 지우지 않는다
//  2. 작업 Hash 를 지우고 , 아직 줄에 남은 번호도 뺀다 ( 오래 멈춘 작업 , 기다리다 그만둔 AI 도우미 질문 )
    private static final String FINISH = """
            if redis.call( 'HGET' , KEYS[1] , 'payload' ) ~= ARGV[1] then return 0 end
            redis.call( 'DEL' , KEYS[1] )
            redis.call( 'LREM' , KEYS[2] , 0 , ARGV[2] )
            return 1
            """;

    private final RedisClient client;                               // 설정이 비어 있으면 null
    private StatefulRedisConnection<String,String> connection;      // finish( ) 가 함께 쓰는 연결 ( 처음 쓸 때 연다 )


//  생성자 : 설정의 주소로 Redis 클라이언트 만들기 ( 연결은 처음 쓸 때 연다 )
    public MarketRedis( @Value ("${ai.jobs.redis.url:}") String url ){
        if( url == null || url.isBlank() ){
            this.client = null;
            return;
        }
        RedisURI redisUri = RedisURI.create( url );
        redisUri.setTimeout( Duration.ofSeconds( 10 ) );     // 명령마다 10초 ( 일꾼이 BRPOP 으로 5초 기다리는 것보다 길게 )
        this.client = RedisClient.create( redisUri );
    }


//  [1] 시황 Redis 설정이 있는지
    public boolean enabled(){
        return client != null;
    }


//  [2] 새 연결 ( 일꾼이 혼자 쓴다 )
    public StatefulRedisConnection<String,String> connect(){
        return client.connect();
    }


//  [3] 끝난 작업 지우기 ( 지웠으면 true , 그사이 다른 작업으로 바뀌었으면 false )
//      kind : 작업 종류 ( market , market-feedback , market-assistant ) , id : 작업 번호 , payload : 부탁할 때 보낸 값 그대로
    public boolean finish( String kind , String id , String payload ){
        String[] keys = { PREFIX + kind + ":job:" + id , PREFIX + kind + ":ready" };
        Long done = shared().sync().eval( FINISH , ScriptOutputType.INTEGER , keys , payload , id );
        return done != null && done == 1;
    }


//  함께 쓰는 연결 ( synchronized : 여러 스레드가 동시에 불러도 연결은 하나만 연다 )
    private synchronized StatefulRedisConnection<String,String> shared(){
        if( connection == null || connection.isOpen() == false ){
            connection = client.connect();
        }
        return connection;
    }


//  [4] 서버가 꺼질 때 연결 닫기
    @Override
    public synchronized void destroy(){
        if( client != null ){
            client.shutdown();
        }
    }

}
