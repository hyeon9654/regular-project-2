package credit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("credit")
public record CreditProperties(String businessZone, boolean infrastructureEnabled,
        Database database, Redis redis, Migrations migrations) {
    public record Database(int port, String jdbcUrl, String username, String password) {
        @Override public String toString() { return "Database[redacted]"; }
    }
    public record Redis(String host, int port, int database, String password) {
        @Override public String toString() { return "Redis[redacted]"; }
    }
    public record Migrations(boolean enabled, String approval, String username, String password) {
        @Override public String toString() { return "Migrations[redacted]"; }
    }
}
