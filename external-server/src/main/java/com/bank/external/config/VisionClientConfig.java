package com.bank.external.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class VisionClientConfig {

    @Bean // 구글 Vision을 부를 때 쓰는 클라이언트
    public RestClient visionClient(RestClient.Builder builder,                  //  RestClient.Builder: RestClient 기본 설정 틀 (시간 제한 3s/5s 포함)
                                   @Value("${google.vision.api-key}") String apiKey) {  // 설정 파일의 구글 키
        return builder
                .baseUrl("https://vision.googleapis.com/v1")                    // 구글 Vision 주소 앞부분
                .defaultHeader("X-Goog-Api-Key", apiKey)                         // 모든 요청 헤더에 키를 붙임
                .build();                                                       // 클라이언트 완성
    }
}