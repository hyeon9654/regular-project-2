package external.transfer;

import external.ExternalApplication;
import external.config.JwtConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@TestConfiguration(proxyBeanMethods = false)
// 새로운 개념: @EnableAutoConfiguration은 웹 서버와 데이터소스 등 필요한 Boot 설정을 등록한다.
@EnableAutoConfiguration
// 새로운 개념: @AutoConfigurationPackage는 Entity와 JPA 저장소를 찾을 루트 패키지를 알려 준다.
@AutoConfigurationPackage(basePackageClasses = ExternalApplication.class)
@EnableJpaAuditing
// 새로운 개념: @ComponentScan의 basePackages는 이름을 나열한 패키지에서 Bean을 찾게 한다.
// 고객 인증과 공통 예외·요청 로그는 실제 코드를 사용한다.
@ComponentScan(basePackages = {
        "external.auth",
        "external.common",
        "external.otp",
        "external.security",
        "external.sms"
})
// 새로운 개념: @Import로 JWT 설정과 실제 거래 Bean만 이름을 지정해 등록한다.
@Import({JwtConfig.class, TransferLedgerConfiguration.class, TransferController.class, TransferService.class})
public class LocalTransferServer {
    @Bean
    RestClient internalClient() {
        // 회원가입 서비스의 의존성을 채우고, 격리 거래 테스트에서 회원가입 요청이 전송되지 않도록 한다.
        RestClient client = mock(RestClient.class);
        when(client.post()).thenThrow(new ResourceAccessException("격리 거래 테스트에서는 회원가입을 실행하지 않습니다"));
        return client;
    }

    public static void main(String[] args) {
        // 두 서버의 임시 주소와 자격만 넘기고, 거래용 Bean은 일반 애플리케이션과 같은 설정으로 생성한다.
        // ===== 기존 코드 =====
        // SpringApplication app = new SpringApplication(ExternalApplication.class, LocalTransferServer.class);
        // ===== 변경 이유 =====
        // 운영 진입점의 전체 스캔은 취합된 mTLS 클라이언트까지 읽어 테스트에 없는 URL과 SSL Bundle을 요구한다.
        // ===== 변경된 코드 =====
        // 위에서 등록한 테스트 구성으로 서버1을 시작한다.
        SpringApplication app = new SpringApplication(LocalTransferServer.class);
        app.setDefaultProperties(Map.of(
                "fink.ledger.client.enabled", "true",
                "fink.ledger.client.journal-enabled", "true",
                "fink.ledger.client.base-url", "http://127.0.0.1:" + Integer.parseInt(System.getenv("FINK_LOCAL_CORE_PORT")),
                "fink.ledger.client.service-secret", System.getenv("FINK_LOCAL_SERVICE_SECRET")));
        app.run(args);
    }
}
