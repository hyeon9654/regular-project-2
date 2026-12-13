package external.transfer;

import external.ExternalApplication;
import external.config.InternalClientConfig;
import external.config.JwtConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

// 팀 공용 클라이언트와 운영 원장 조회 설정을 함께 로딩한다.
@TestConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@AutoConfigurationPackage(basePackageClasses = ExternalApplication.class)
@EnableJpaAuditing
@ComponentScan(basePackages = {"external.common", "external.security"})
@Import({InternalClientConfig.class, JwtConfig.class, TransferLedgerConfiguration.class,
        external.account.AccountReadController.class, TransferController.class, TransferService.class, RecipientController.class, RecipientLookupLimit.class, LedgerCopySync.class, LedgerCopyBatchStore.class, CopySyncFixture.class})
public class LocalMtlsTransferServer {
    public static void main(String[] args) {
        SpringApplication.run(LocalMtlsTransferServer.class, args);
    }
}
