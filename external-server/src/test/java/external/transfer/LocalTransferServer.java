package external.transfer;

import external.ExternalApplication;
import external.ai.AiJobs;
import external.config.JwtConfig;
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
import org.springframework.jdbc.core.JdbcTemplate;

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
@Import({JwtConfig.class, TransferController.class, TransferService.class, FdsClient.class,
        AiJobs.class, LedgerQueue.class})
public class LocalTransferServer {
    @Bean
    LedgerClient ledgerClient(LedgerQueue queue,
                              @Value("${fink.local.crash-point:}") String crashPoint,
                              @Value("${fink.local.crash-request:}") String crashRequest) {
        // 원장은 실제와 같이 Redis 스트림 큐로 부른다. 지정한 요청만 큐에 넣기 직전에 멈춰 커밋 경계를 확인한다.
        return new LedgerClient(queue) {
            @Override
            public String post(Long member, TransferCreateRequest request) {
                haltAt("after-claim", crashPoint, crashRequest, request);
                return super.post(member, request);
            }
        };
    }

    @Bean
    @ConditionalOnProperty(name = "fink.local.write-enabled", havingValue = "true", matchIfMissing = true)
    TransferJournal transferJournal(JdbcTemplate jdbc, TransferRepository repository) {
        // 원장을 호출한 뒤에야 DB1 결과 갱신이 불가능하다는 사실을 발견하지 않도록 확인한다.
        if (repository.missingAccountProjection()) {
            throw new IllegalStateException("DB1 요청 소유권 확인에 필요한 계좌 사본을 읽을 수 없습니다");
        }
        Boolean canRecordOutcome = jdbc.queryForObject("""
                SELECT has_column_privilege(to_regclass('transfer'), 'status', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer'), 'result_tx_no', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer'), 'processed_at', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'dispatch_stage', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'attempts', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'fds_failure', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'rejection', 'UPDATE')
                """, Boolean.class);
        if (!Boolean.TRUE.equals(canRecordOutcome)) {
            throw new IllegalStateException("DB1 거래 처리 결과를 저장할 UPDATE 권한을 확인하세요");
        }
        return new TransferJournal(jdbc, repository);
    }

    @Bean
    @ConditionalOnProperty(name = "fink.local.write-enabled", havingValue = "true", matchIfMissing = true)
    TransferExecution transferExecution(TransferJournal journal, LedgerClient client, FdsClient fds,
                                        @Value("${fink.local.fds.use-queue:false}") boolean useQueue,
                                        @Value("${fink.local.crash-point:}") String crashPoint,
                                        @Value("${fink.local.crash-request:}") String crashRequest) {
        // 기존 성공 거래 시나리오의 통과 조건은 테스트 진입점에만 둔다.
        TransferRiskCheck riskCheck = useQueue ? fds : (member, request) -> java.time.Instant.now().plusSeconds(300);
        return new TransferExecution(journal, client, (member, request) -> {
            haltAt("after-reserve", crashPoint, crashRequest, request);
            var expiresAt = riskCheck.requireApproval(member, request);
            haltAt("after-fds", crashPoint, crashRequest, request);
            return expiresAt;
        });
    }

    // 지정한 요청만 격리 JVM에서 즉시 중단해 커밋 경계를 확인한다.
    private static void haltAt(String boundary, String crashPoint, String crashRequest, TransferCreateRequest request) {
        if (boundary.equals(crashPoint) && crashRequest.equals(request.getRequestNo())) {
            Runtime.getRuntime().halt(78);
        }
    }

    public static void main(String[] args) {
        // 거래 쓰기는 격리 회귀 실행기에서만 등록한다.
        // ===== 기존 코드 =====
        // SpringApplication app = new SpringApplication(ExternalApplication.class, LocalTransferServer.class);
        // ===== 변경 이유 =====
        // 운영 진입점의 전체 스캔은 테스트에 필요 없는 Bean까지 읽는다.
        // ===== 변경된 코드 =====
        // 위에서 등록한 테스트 구성으로 서버1을 시작한다.
        SpringApplication.run(LocalTransferServer.class, args);
    }
}
