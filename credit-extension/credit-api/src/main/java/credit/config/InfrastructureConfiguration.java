package credit.config;

import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "credit.infrastructure-enabled", havingValue = "true")
public class InfrastructureConfiguration {
    @Bean
    @ConditionalOnProperty(name = "credit.database-enabled", havingValue = "true")
    DataSource creditDataSource(CreditProperties properties) {
        var db = properties.database();
        InfrastructureSafety.database(db, db.username(), false);
        InfrastructureSafety.credentials(db.password());
        // Construction is lazy: health/readiness is the first possible runtime connection.
        var source = new DriverManagerDataSource(db.jdbcUrl(), db.username(), db.password());
        source.setDriverClassName("org.postgresql.Driver");
        return source;
    }

    @Bean
    @ConditionalOnProperty(name = "credit.redis-enabled", havingValue = "true")
    LettuceConnectionFactory creditRedisConnectionFactory(CreditProperties properties) {
        var settings = properties.redis();
        InfrastructureSafety.redis(settings);
        InfrastructureSafety.credentials(settings.password());
        var redis = new RedisStandaloneConfiguration(settings.host(), settings.port());
        redis.setDatabase(settings.database());
        redis.setPassword(RedisPassword.of(settings.password()));
        var client = LettuceClientConfiguration.builder().commandTimeout(Duration.ofSeconds(2)).build();
        return new LettuceConnectionFactory(redis, client);
    }
}
