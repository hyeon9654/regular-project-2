package credit.config;

import java.util.Set;

/** Checks a connection target before any connection object is constructed. */
public final class InfrastructureSafety {
    private static final Set<Integer> RESERVED_PORTS = Set.of(5432, 5433, 6379, 16379);
    private InfrastructureSafety() { }

    public static void database(CreditProperties.Database db, String user, boolean migration) {
        port(db.port());
        String expected = "jdbc:postgresql://127.0.0.1:" + db.port() + "/fink_credit_dev";
        // Exact comparison also rejects query parameters, alternate hosts and multi-host URLs.
        if (!expected.equals(db.jdbcUrl()) || !(migration ? "fink_credit_migrator" : "fink_credit_app").equals(user)) {
            throw new IllegalStateException("CREDIT_DATABASE_TARGET_REJECTED");
        }
    }

    public static void redis(CreditProperties.Redis redis) {
        port(redis.port());
        if (!"127.0.0.1".equals(redis.host()) || redis.database() != 0) {
            throw new IllegalStateException("CREDIT_REDIS_TARGET_REJECTED");
        }
    }

    public static void credentials(String password) {
        if (password == null || password.isBlank() || password.startsWith("REPLACE_")) {
            throw new IllegalStateException("CREDIT_LOCAL_CREDENTIAL_REQUIRED");
        }
    }

    private static void port(int port) {
        if (port < 1024 || port > 65535 || RESERVED_PORTS.contains(port)) {
            throw new IllegalStateException("CREDIT_DEDICATED_PORT_REQUIRED");
        }
    }
}
