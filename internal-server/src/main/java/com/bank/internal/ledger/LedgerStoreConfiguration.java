package com.bank.internal.ledger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

// DB2에 요청 연결 계약이 준비된 환경에서 JdbcTemplate을 기존 원장 트랜잭션에 연결한다.
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "fink.ledger.store", name = "enabled", havingValue = "true")
public class LedgerStoreConfiguration {
    @Bean
    JdbcLedgerRequestStore ledgerRequestStore(JdbcTemplate jdbc) {
        return new JdbcLedgerRequestStore(jdbc);
    }
}
