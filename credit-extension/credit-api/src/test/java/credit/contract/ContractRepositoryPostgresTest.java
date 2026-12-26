package credit.contract;

import credit.config.CreditProperties;
import credit.config.InfrastructureSafety;
import credit.contract.domain.*;
import credit.contract.repository.ContractRepository;
import credit.contract.service.ContractService;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** Opt-in real PostgreSQL only; the default build never opens a DB connection. */
@EnabledIfEnvironmentVariable(named="CREDIT_PG_TESTS", matches="true")
class ContractRepositoryPostgresTest {
    static JdbcTemplate jdbc;
    static ContractRepository repository;
    static ContractService service;
    static TransactionTemplate transactions;

    @BeforeAll static void dedicatedTargetOnly() {
        String url=System.getenv("CREDIT_DB_URL");
        String password=System.getenv("CREDIT_DB_PASSWORD");
        InfrastructureSafety.database(new CreditProperties.Database(15432,url,"fink_credit_app",password),"fink_credit_app",false);
        InfrastructureSafety.credentials(password);
        var source=new DriverManagerDataSource(url,"fink_credit_app",password);
        jdbc=new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).isEqualTo("fink_credit_dev");
        assertThat(jdbc.queryForObject("SELECT current_user",String.class)).isEqualTo("fink_credit_app");
        assertThat(jdbc.queryForObject("SELECT host(inet_server_addr())",String.class)).isEqualTo("127.0.0.1");
        assertThat(jdbc.queryForObject("SELECT inet_server_port()",Integer.class)).isEqualTo(15432);
        assertThat(jdbc.queryForObject("SELECT project_code FROM credit_guard.environment_marker WHERE singleton",String.class))
                .isEqualTo("credit-extension-dev-v1");
        repository=new ContractRepository(jdbc);
        transactions=new TransactionTemplate(new DataSourceTransactionManager(source));
        service=new ContractService(repository,transactions,Clock.system(ZoneId.of("Asia/Seoul")));
    }

    static UUID fixture(ContractStatus status) {
        UUID member=UUID.randomUUID(), account=UUID.randomUUID(), contract=UUID.randomUUID();
        jdbc.update("INSERT INTO credit.test_member(member_id,display_name) VALUES(?,'PHASE03_JAVA_TEST')",member);
        jdbc.update("INSERT INTO credit.ledger_account(ledger_account_id,code,account_class,normal_side) VALUES(?,?,'ASSET','DEBIT')",account,"PHASE03-"+account);
        LocalDate start=LocalDate.now(ZoneId.of("Asia/Seoul"));
        jdbc.update("INSERT INTO credit.loan_contract(contract_id,member_id,principal_ledger_account_id,agreed_limit,used_principal,"
                +"status,start_date,maturity_date,annual_rate,payment_day,created_at,updated_at) "
                +"VALUES(?,?,?,500000,0,?,?,?,0.05,15,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                contract,member,account,status.name(),Date.valueOf(start),Date.valueOf(start.plusYears(1)));
        return contract;
    }

    @Test void jdbcSnapshotHydrationAndRemainingLimit() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly(); UUID id=fixture(ContractStatus.ACTIVE);
            LoanContract c=service.get(id);
            assertThat(c.availableLimit()).isEqualByComparingTo(new BigDecimal("500000"));
            assertThat(c.status()).isEqualTo(ContractStatus.ACTIVE);
            assertThat(c.version()).isZero();
            assertThat(service.assessDrawdown(id)).isEqualTo(DrawdownEligibility.Decision.RESTRICTION_OR_UNKNOWN);
        });
    }
    @Test void persistedStructuralTransitionAndOptimisticVersionConflict() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly(); UUID id=fixture(ContractStatus.AGREEMENT_PENDING);
            LoanContract before=repository.findForUpdate(id).orElseThrow();
            LoanContract after=repository.saveTransition(before,ContractStatus.ACTIVE,Instant.now());
            assertThat(repository.findById(id).orElseThrow()).isEqualTo(after);
            assertThatThrownBy(() -> repository.saveTransition(before,ContractStatus.ACTIVE,Instant.now()))
                    .hasMessage("CONTRACT_VERSION_CONFLICT");
        });
    }
    @Test void applicationBoundaryRejectsWorkflowBypassAndRollsBack() {
        UUID[] id=new UUID[1];
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly(); id[0]=fixture(ContractStatus.AGREEMENT_PENDING);
            assertThatThrownBy(() -> service.changeStatus(id[0],0,ContractStatus.ACTIVE))
                    .hasMessage("CONTRACT_LIFECYCLE_WORKFLOW_NOT_IMPLEMENTED");
            assertThat(repository.findById(id[0]).orElseThrow().status()).isEqualTo(ContractStatus.AGREEMENT_PENDING);
        });
        assertThat(repository.findById(id[0])).isEmpty();
    }
    @Test void missingInvalidTransitionAndStaleVersionAreExplicit() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID())).hasMessage("CONTRACT_NOT_FOUND");
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly(); UUID id=fixture(ContractStatus.CLOSED);
            assertThatThrownBy(() -> service.changeStatus(id,0,ContractStatus.ACTIVE))
                    .hasMessage("INVALID_CONTRACT_TRANSITION");
        });
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly(); UUID id=fixture(ContractStatus.ACTIVE);
            assertThatThrownBy(() -> service.changeStatus(id,1,ContractStatus.CLOSED))
                    .hasMessage("CONTRACT_VERSION_CONFLICT");
        });
    }
}
