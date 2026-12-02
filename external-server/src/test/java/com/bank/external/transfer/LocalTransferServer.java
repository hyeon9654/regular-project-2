package com.bank.external.transfer;

import com.bank.external.ExternalApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

@TestConfiguration(proxyBeanMethods = false)
public class LocalTransferServer {
    public static void main(String[] args) {
        SpringApplication.run(new Class<?>[]{ExternalApplication.class, LocalTransferServer.class}, args);
    }

    @Bean
    TransferJournal journal(JdbcTemplate jdbc, TransferRepository repository) {
        return new TransferJournal(jdbc, repository);
    }

    @Bean
    TransferExecution execution(TransferJournal journal) {
        LedgerClient client = new LedgerClient(Integer.parseInt(System.getenv("FINK_LOCAL_CORE_PORT")),
                System.getenv("FINK_LOCAL_SERVICE_SECRET"));
        return new TransferExecution(journal, client);
    }
}
