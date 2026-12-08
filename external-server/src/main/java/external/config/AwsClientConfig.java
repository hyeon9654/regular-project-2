package external.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.rekognition.RekognitionClient;

import java.time.Duration;

@Configuration
public class AwsClientConfig {

    @Bean // 얼굴 비교(AWS Rekognition)를 부를 때 쓰는 클라이언트
    public RekognitionClient faceClient() {                         // AWS 제공 RekognitionClient: 요청에 서명을 붙여 Rekognition에 보내 준다
        return RekognitionClient.builder()
                .region(Region.AP_NORTHEAST_2)                      // 서울에 있는 AWS를 부름
                .overrideConfiguration(setting -> setting    // 기본 설정 중 바꿀 것만 적기
                        .apiCallTimeout(Duration.ofSeconds(10)))    // 다시 시도까지 합쳐서 10초 안에 답이 없으면 실패
                .build();
    }
}