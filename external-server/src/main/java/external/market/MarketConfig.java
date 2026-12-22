package external.market;

import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.client.RestClient;

/*
    시황 설정

    [1] @EnableScheduling : @Scheduled 가 붙은 메소드를 정해진 시각에 저절로 실행하게 켠다 ( MarketScheduler )
        서버1 전체에 걸리는 설정이라 , 다른 팀원도 @Scheduled 를 붙이면 같이 돌아간다
    [2] marketClient : ECOS , KRX 같은 바깥 시장 자료 API 를 부를 때 쓰는 클라이언트
        서버1 공통 설정은 응답을 5초만 기다리지만 , 시장 자료는 파이썬 수집기처럼 20초까지 기다린다
    [3] geminiClient : Gemini 를 부를 때 쓰는 클라이언트 ( 질문 답은 수십 초 걸릴 수 있어서 2분까지 기다린다 )
    [4] marketTaskScheduler : 시황 예약 작업만 도는 스레드 2개 ( 12-22 , MarketScheduler 의 @Scheduled 가 scheduler 로 고른다 )
        텔레그램 수집은 한 번에 1~3분 걸리고 거래일 6시 ~ 18시 10분마다 돈다 ==>> 팀원 예약 작업과 스레드를 나눠 쓰지 않게 따로 둔다
        2개 : 8시 ECOS · KRX 수집과 8시 텔레그램 수집이 같은 시각에 함께 돈다 ( 1개면 하나가 끝날 때까지 다른 하나가 늦게 시작한다 )
        defaultCandidate = false : 이름으로 고른 곳에서만 쓴다 ( 이름 없이 @Scheduled 를 붙인 팀원 작업이 고르는 기본 스레드는 그대로 )
    서버3 시황 과는 HTTP 가 아니라 Redis 로 주고받는다 ( 12-14 , MarketRedis )
*/

@Configuration
@EnableScheduling
public class MarketConfig {

//  RestClient.Builder : 서버1 이 만들어 주는 RestClient 기본 틀 ( 받은 JSON 을 Map 으로 바꾸는 설정이 들어 있다 )
    @Bean
    public RestClient marketClient( RestClient.Builder builder ){

    //  1. 기다리는 시간 정하기
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout( Duration.ofSeconds( 5 ) );     // 연결 5초
        factory.setReadTimeout( Duration.ofSeconds( 20 ) );       // 응답 20초 ( 파이썬 timeout = 20 과 같음 )

    //  2. 클라이언트 만들기
        return builder.requestFactory( factory ).build();
    }

//  Gemini 클라이언트 ( 틀은 요청마다 새로 받으므로 marketClient 의 설정과 섞이지 않는다 )
    @Bean
    public RestClient geminiClient( RestClient.Builder builder ){
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout( Duration.ofSeconds( 5 ) );     // 연결 5초
        factory.setReadTimeout( Duration.ofSeconds( 120 ) );      // 응답 2분
        return builder.requestFactory( factory ).build();
    }

//  시황 예약 작업 스레드 ( 이름이 market- 으로 시작해서 로그에서 시황 작업인지 바로 보인다 )
    @Bean (defaultCandidate = false)
    public TaskScheduler marketTaskScheduler(){
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize( 2 );
        scheduler.setThreadNamePrefix( "market-" );
        return scheduler;
    }

}
