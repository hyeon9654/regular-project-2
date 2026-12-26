package credit.config;

import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "credit.migrations.enabled", havingValue = "true")
public class MigrationConfiguration {
    @Bean
    public ApplicationRunner approvedCreditMigration(CreditProperties properties) {
        var migration = properties.migrations();
        MigrationSafety.approval(migration);
        InfrastructureSafety.database(properties.database(), migration.username(), true);
        InfrastructureSafety.credentials(migration.password());
        return args -> {
            var source = new DriverManagerDataSource(properties.database().jdbcUrl(),
                    migration.username(), migration.password());
            MigrationSafety.identity(new JdbcTemplate(source));
            Flyway.configure().dataSource(source).locations("classpath:migrations")
                    .schemas("credit").defaultSchema("credit").createSchemas(false)
                    .cleanDisabled(true).baselineOnMigrate(false).validateMigrationNaming(true)
                    .load().migrate();
            new JdbcTemplate(source).execute("REVOKE ALL ON credit.flyway_schema_history FROM fink_credit_app");
        };
    }
}
