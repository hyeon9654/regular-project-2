package credit;

import credit.config.CreditProperties;
import credit.config.InfrastructureSafety;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class InfrastructureSafetyTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:15432/fink_ledger",
            "jdbc:postgresql://127.0.0.1:15432/bank_external",
            "jdbc:postgresql://localhost:15432/fink_credit_dev",
            "jdbc:postgresql://remote:15432/fink_credit_dev",
            "jdbc:postgresql://127.0.0.1:15432/fink_credit_dev?currentSchema=public",
            "jdbc:postgresql://127.0.0.1:15432,127.0.0.1:5432/fink_credit_dev"})
    void rejectsOtherDatabaseTargetsWithoutConnecting(String url) {
        var db = new CreditProperties.Database(15432, url, "fink_credit_app", "");
        assertThatThrownBy(() -> InfrastructureSafety.database(db, db.username(), false))
                .hasMessage("CREDIT_DATABASE_TARGET_REJECTED");
    }

    @ParameterizedTest @ValueSource(ints = {5432, 5433, 6379, 16379, 0, 65536})
    void rejectsSharedOrInvalidRedisPorts(int port) {
        assertThatThrownBy(() -> InfrastructureSafety.redis(new CreditProperties.Redis("127.0.0.1", port, 0, "")))
                .hasMessage("CREDIT_DEDICATED_PORT_REQUIRED");
    }

    @Test void allowsAnExplicitDedicatedPortChange() {
        var db = new CreditProperties.Database(25432, "jdbc:postgresql://127.0.0.1:25432/fink_credit_dev", "fink_credit_app", "");
        assertThatCode(() -> InfrastructureSafety.database(db, db.username(), false)).doesNotThrowAnyException();
    }

    @Test void rejectsOriginalDatabaseRole() {
        var db = new CreditProperties.Database(15432, "jdbc:postgresql://127.0.0.1:15432/fink_credit_dev", "fink_ledger_app", "");
        assertThatThrownBy(() -> InfrastructureSafety.database(db, db.username(), false)).hasMessage("CREDIT_DATABASE_TARGET_REJECTED");
    }

    @Test void rejectsRemoteOrSharedRedisDatabase() {
        assertThatThrownBy(() -> InfrastructureSafety.redis(new CreditProperties.Redis("remote", 16380, 0, ""))).hasMessage("CREDIT_REDIS_TARGET_REJECTED");
        assertThatThrownBy(() -> InfrastructureSafety.redis(new CreditProperties.Redis("127.0.0.1", 16380, 1, ""))).hasMessage("CREDIT_REDIS_TARGET_REJECTED");
    }

    @Test void doesNotExposeCredentialsInRecordOutput() {
        assertThat(new CreditProperties.Database(15432, "private-url", "user", "private-value").toString())
                .isEqualTo("Database[redacted]");
    }
}
