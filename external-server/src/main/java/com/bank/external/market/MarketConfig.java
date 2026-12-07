package com.bank.external.market;

import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

/*
    시황 설정

    [1] @EnableScheduling : @Scheduled 가 붙은 메소드를 정해진 시각에 저절로 실행하게 켠다 ( MarketScheduler )
        서버1 전체에 걸리는 설정이라 , 다른 팀원도 @Scheduled 를 붙이면 같이 돌아간다
    [2] marketClient : ECOS , KRX 같은 바깥 시장 자료 API 를 부를 때 쓰는 클라이언트
        서버1 공통 설정은 응답을 5초만 기다리지만 , 시장 자료는 파이썬 수집기처럼 20초까지 기다린다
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

}
