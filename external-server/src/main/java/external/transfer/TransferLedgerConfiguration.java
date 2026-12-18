package external.transfer;

import external.queue.LedgerQueue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

// 운영에서는 원장 조회 연결만 구성한다.
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "fink.ledger.client", name = "enabled", havingValue = "true")
public class TransferLedgerConfiguration {
    @Bean
    LedgerClient ledgerClient(@Value("${internal.url}") String internalUrl,
                              RestClient.Builder builder, SslBundles bundles,
                              LedgerQueue queue) {                  // 옮긴 메서드는 Redis 큐로 묻는다
        // 팀 클라이언트와 같은 주소 및 인증서 묶음을 사용하고, 요청 제한은 원장에만 적용한다.
        return new LedgerClient(internalUrl, builder, bundles.getBundle("internal"), queue);
    }
}
