package com.bank.external.transfer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

// 읽기 연결을 먼저 구성하고, DB1 접수 계약까지 준비한 환경에서만 쓰기 경로를 함께 연다.
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "fink.ledger.client", name = "enabled", havingValue = "true")
public class TransferLedgerConfiguration {
    @Bean
    LedgerClient ledgerClient(@Value("${fink.ledger.client.base-url}") String baseUrl,
                              @Value("${fink.ledger.client.service-secret}") String serviceSecret) {
        return new LedgerClient(baseUrl, serviceSecret);
    }

    @Bean
    @ConditionalOnProperty(prefix = "fink.ledger.client", name = "journal-enabled", havingValue = "true")
    TransferJournal transferJournal(JdbcTemplate jdbc, TransferRepository repository) {
        // 원장을 호출한 뒤에야 DB1 결과 갱신이 불가능하다는 사실을 발견하지 않도록 확인한다.
        if (repository.missingAccountProjection()) {
            throw new IllegalStateException("DB1 요청 소유권 확인에 필요한 계좌 사본을 읽을 수 없습니다");
        }
        Boolean canRecordOutcome = jdbc.queryForObject("""
                SELECT has_column_privilege(to_regclass('transfer'), 'status', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer'), 'result_tx_no', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer'), 'processed_at', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'attempts', 'UPDATE')
                   AND has_column_privilege(to_regclass('transfer_intent'), 'rejection', 'UPDATE')
                """, Boolean.class);
        if (!Boolean.TRUE.equals(canRecordOutcome)) {
            throw new IllegalStateException("DB1 거래 처리 결과를 저장할 UPDATE 권한을 확인하세요");
        }
        return new TransferJournal(jdbc, repository);
    }

    @Bean
    @ConditionalOnProperty(prefix = "fink.ledger.client", name = "journal-enabled", havingValue = "true")
    TransferExecution transferExecution(TransferJournal journal, LedgerClient client) {
        return new TransferExecution(journal, client);
    }
}
