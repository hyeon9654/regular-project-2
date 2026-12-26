package credit;

import credit.config.CreditProperties;
import credit.config.MigrationConfiguration;
import credit.config.MigrationSafety;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class MigrationSafetyTest {
    @Test void noRunnerWithoutHumanApproval() {
        var settings = new CreditProperties("Asia/Seoul", false,
                new CreditProperties.Database(15432, "jdbc:postgresql://127.0.0.1:15432/fink_credit_dev", "fink_credit_app", ""),
                new CreditProperties.Redis("127.0.0.1", 16380, 0, ""),
                new CreditProperties.Migrations(true, "", "fink_credit_migrator", ""));
        assertThatThrownBy(() -> new MigrationConfiguration().approvedCreditMigration(settings))
                .hasMessage("CREDIT_MIGRATION_APPROVAL_REQUIRED");
    }

    @Test void wrongDatabaseFailsBeforeMarkerQuery() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn("existing_database");
        assertThatThrownBy(() -> MigrationSafety.identity(jdbc)).hasMessage("CREDIT_DATABASE_IDENTITY_REJECTED");
        verify(jdbc).queryForObject("SELECT current_database()", String.class);
        verifyNoMoreInteractions(jdbc);
    }

    @Test void markerMustExistBeforeMigration() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn("fink_credit_dev");
        when(jdbc.queryForObject("SELECT current_user", String.class)).thenReturn("fink_credit_migrator");
        when(jdbc.queryForObject("SELECT project_code FROM credit_guard.environment_marker WHERE singleton = true", String.class)).thenReturn("different-project");
        assertThatThrownBy(() -> MigrationSafety.identity(jdbc)).hasMessage("CREDIT_DATABASE_IDENTITY_REJECTED");
    }

    @Test void validIdentityCanBeCheckedWithNoNetwork() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn("fink_credit_dev");
        when(jdbc.queryForObject("SELECT current_user", String.class)).thenReturn("fink_credit_migrator");
        when(jdbc.queryForObject("SELECT project_code FROM credit_guard.environment_marker WHERE singleton = true", String.class)).thenReturn("credit-extension-dev-v1");
        assertThatCode(() -> MigrationSafety.identity(jdbc)).doesNotThrowAnyException();
    }
}
