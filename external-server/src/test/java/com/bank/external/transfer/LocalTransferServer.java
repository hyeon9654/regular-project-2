package com.bank.external.transfer;

import com.bank.external.ExternalApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import java.util.Map;

@TestConfiguration(proxyBeanMethods = false)
public class LocalTransferServer {
    public static void main(String[] args) {
        // 두 서버의 임시 주소와 자격만 넘기고, 거래용 Bean은 일반 애플리케이션과 같은 설정으로 생성한다.
        SpringApplication app = new SpringApplication(ExternalApplication.class, LocalTransferServer.class);
        app.setDefaultProperties(Map.of(
                "fink.ledger.client.enabled", "true",
                "fink.ledger.client.journal-enabled", "true",
                "fink.ledger.client.base-url", "http://127.0.0.1:" + Integer.parseInt(System.getenv("FINK_LOCAL_CORE_PORT")),
                "fink.ledger.client.service-secret", System.getenv("FINK_LOCAL_SERVICE_SECRET")));
        app.run(args);
    }
}
