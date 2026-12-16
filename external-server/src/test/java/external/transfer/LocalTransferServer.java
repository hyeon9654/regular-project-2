package external.transfer;

import external.ExternalApplication;
import external.ai.AiJobs;
import external.config.JwtConfig;
import external.incident.IncidentService;
import external.queue.LedgerQueue;
import external.transfer.dto.TransferCreateRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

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
        "external.incident",
        "external.notification",
        "external.otp",
        "external.security",
        "external.sms"
})
// 새로운 개념: @Import로 JWT 설정과 실제 거래 Bean만 이름을 지정해 등록한다.
@Import({JwtConfig.class, TransferController.class, TransferService.class, FdsClient.class,
        AiJobs.class, LedgerQueue.class})
public class LocalTransferServer {
    @Bean
    RestClient internalClient() {
        // 회원가입 서비스의 의존성을 채우고, 격리 거래 테스트에서 회원가입 요청이 전송되지 않도록 한다.
        RestClient client = mock(RestClient.class);
        when(client.post()).thenThrow(new ResourceAccessException("격리 거래 테스트에서는 회원가입을 실행하지 않습니다"));
        return client;
    }

    @Bean
    LedgerClient ledgerClient(@Value("${fink.local.crash-point:}") String crashPoint,
                              @Value("${fink.local.crash-request:}") String crashRequest) {
        int port = Integer.parseInt(System.getenv("FINK_LOCAL_CORE_PORT"));
        String secret = System.getenv("FINK_LOCAL_SERVICE_SECRET");
        if (port <= 0 || port > 65535 || secret == null || secret.length() < 32) {
            throw new IllegalArgumentException("격리 원장 서버 설정을 확인하세요");
        }
        HttpClient transport = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofSeconds(5));
        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).requestFactory(factory)
                .defaultHeaders(headers -> headers.setBasicAuth("fink-external", secret)).build();
        return new LedgerClient(client) {
            @Override
            public String post(Long member, TransferCreateRequest request) {
                haltAt("after-claim", crashPoint, crashRequest, request);
                return super.post(member, request);
            }
        };
    }

    @Bean
    @ConditionalOnProperty(name = "fink.local.write-enabled", havingValue = "true", matchIfMissing = true)
    TransferJournal transferJournal(JdbcTemplate jdbc, TransferRepository repository, IncidentService incidents) {
        // 원장을 호출한 뒤에야 DB1 결과 갱신이 불가능하다는 사실을 발견하지 않도록 확인한다.
        if (repository.missingAccountProjection()) {
            throw new IllegalStateException("DB1 요청 소유권 확인에 필요한 계좌 사본을 읽을 수 없습니다");
        }
        Boolean canRecordOutcome = jdbc.queryForObject("""
                SELECT has_column_privilege(to_regclass('transfer'), 'status', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer'), 'result_tx_no', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer'), 'processed_at', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'dispatch_stage', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'fds_failure', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'rejection', 'UPDATE')
                """, Boolean.class);
        if (!Boolean.TRUE.equals(canRecordOutcome)) {
            throw new IllegalStateException("DB1 거래 처리 결과를 저장할 UPDATE 권한을 확인하세요");
        }
        return new TransferJournal(jdbc, repository, incidents);
    }

    @Bean
    @ConditionalOnProperty(name = "fink.local.write-enabled", havingValue = "true", matchIfMissing = true)
    TransferExecution transferExecution(TransferJournal journal, LedgerClient client, FdsClient fds,
                                        @Value("${fink.local.fds.use-queue:false}") boolean useQueue,
                                        @Value("${fink.local.crash-point:}") String crashPoint,
                                        @Value("${fink.local.crash-request:}") String crashRequest) {
        // 기존 성공 거래 시나리오의 통과 조건은 테스트 진입점에만 둔다.
        TransferRiskCheck riskCheck = useQueue ? fds : request -> {};
        return new TransferExecution(journal, client, request -> {
            haltAt("after-reserve", crashPoint, crashRequest, request);
            riskCheck.requireApproval(request);
            haltAt("after-fds", crashPoint, crashRequest, request);
        });
    }

    // 지정한 요청만 격리 JVM에서 즉시 중단해 커밋 경계를 확인한다.
    private static void haltAt(String boundary, String crashPoint, String crashRequest, TransferCreateRequest request) {
        if (boundary.equals(crashPoint) && crashRequest.equals(request.getRequestNo())) {
            Runtime.getRuntime().halt(78);
        }
    }

    public static void main(String[] args) {
        // 거래 쓰기와 HTTP Basic은 격리 회귀 실행기에서만 등록한다.
        // ===== 기존 코드 =====
        // SpringApplication app = new SpringApplication(ExternalApplication.class, LocalTransferServer.class);
        // ===== 변경 이유 =====
        // 운영 진입점의 전체 스캔은 취합된 mTLS 클라이언트까지 읽어 테스트에 없는 URL과 SSL Bundle을 요구한다.
        // ===== 변경된 코드 =====
        // 위에서 등록한 테스트 구성으로 서버1을 시작한다.
        SpringApplication.run(LocalTransferServer.class, args);
    }
}
