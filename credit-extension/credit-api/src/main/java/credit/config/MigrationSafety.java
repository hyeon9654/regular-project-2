package credit.config;

import org.springframework.jdbc.core.JdbcTemplate;

/** The provisioned marker must predate Flyway. It is not a Flyway-created assertion. */
public final class MigrationSafety {
    public static final String APPROVAL = "CREDIT_DEV_MIGRATION_APPROVED";
    private MigrationSafety() { }

    public static void approval(CreditProperties.Migrations settings) {
        if (!settings.enabled() || !APPROVAL.equals(settings.approval())) {
            throw new IllegalStateException("CREDIT_MIGRATION_APPROVAL_REQUIRED");
        }
    }

    public static void identity(JdbcTemplate jdbc) {
        if (!"fink_credit_dev".equals(jdbc.queryForObject("SELECT current_database()", String.class))
                || !"fink_credit_migrator".equals(jdbc.queryForObject("SELECT current_user", String.class))
                || !"credit-extension-dev-v1".equals(jdbc.queryForObject(
                    "SELECT project_code FROM credit_guard.environment_marker WHERE singleton = true", String.class))) {
            throw new IllegalStateException("CREDIT_DATABASE_IDENTITY_REJECTED");
        }
    }
}
