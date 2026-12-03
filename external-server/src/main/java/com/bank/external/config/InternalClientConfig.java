package com.bank.external.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.autoconfigure.RestClientSsl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class InternalClientConfig {

    @Bean // 내부 서버를 부를때 쓰는 클라이언트
    public RestClient internalClient(RestClient.Builder builder // RestClient.Builder : RestClient 기본 설정 틀
            , RestClientSsl ssl                                 // RestClientSsl : 설정 파일의 SSL 묶음을 RestClient에 끼워 준다
            , @Value("${internal.url}")String internalUrl){
        return builder
                .baseUrl(internalUrl)   // 모든 요청 앞에
                .apply(ssl.fromBundle("internal")) // 'internal' 묶음(서버1 신분증 + fink-ca)으로 mTls 연결
                .build();   // 클라이언트 완성
    }
}
