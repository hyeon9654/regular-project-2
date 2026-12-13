package external.transfer;

import external.common.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** 운영 JWT/mTLS 경로를 재사용한다. FDS 승인 대체는 이 테스트 진입점에서만 존재한다. */
@TestConfiguration(proxyBeanMethods = false)
@Import(LocalMtlsTransferServer.class)
public class LocalMtlsAccountAuthServer {
    @Bean TransferJournal journal(JdbcTemplate jdbc, TransferRepository repository) {
        return new TransferJournal(jdbc, repository);
    }
    @Bean TransferExecution execution(TransferJournal journal, LedgerClient client,
            @Value("${fink.local.auth.fds-pending:false}") boolean pending) {
        return new TransferExecution(journal, client, request -> {
            if (pending) throw new BusinessException(TransferErrorCode.FDS_PENDING);
            // 명시적인 모의 FDS 승인 fixture. 실제 FdsClient/승인 계약은 변경하지 않는다.
        });
    }
    public static void main(String[] args) {
        SpringApplication.run(LocalMtlsAccountAuthServer.class, args);
    }
}
