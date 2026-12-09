package external.market;

import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import lombok.RequiredArgsConstructor;

/*
    시황 설정

    [1] @EnableScheduling : @Scheduled 가 붙은 메소드를 정해진 시각에 저절로 실행하게 켠다 ( MarketScheduler )
        서버1 전체에 걸리는 설정이라 , 다른 팀원도 @Scheduled 를 붙이면 같이 돌아간다
    [2] marketClient : ECOS , KRX 같은 바깥 시장 자료 API 와 서버4 ( 시황 ) 를 부를 때 쓰는 클라이언트
        서버1 공통 설정은 응답을 5초만 기다리지만 , 시장 자료는 파이썬 수집기처럼 20초까지 기다린다
    [3] geminiClient : Gemini 를 부를 때 쓰는 클라이언트 ( 질문 답은 수십 초 걸릴 수 있어서 2분까지 기다린다 )
    [4] WebMvcConfigurer : 스프링 MVC 설정에 우리 것을 더할 때 붙인다
        addInterceptors : /internal/market/** 주소에만 토큰 문지기 ( InternalToken ) 를 세운다
*/

@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class MarketConfig implements WebMvcConfigurer {

    private final InternalToken internalToken;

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

//  서버4 내부 주소에 토큰 문지기 세우기
    @Override
    public void addInterceptors( InterceptorRegistry registry ){
        registry.addInterceptor( internalToken ).addPathPatterns( "/internal/market/**" );
    }

}
