package credit.drawdown;
import credit.contract.repository.ContractRepository;
import credit.drawdown.domain.*;
import credit.repayment.domain.*;
import credit.repayment.repository.RepaymentRepository;
import credit.repayment.service.RepaymentService;
import java.math.BigDecimal;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static credit.drawdown.DrawdownPostgresTest.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="CREDIT_PG_TESTS",matches="true")
class RepaymentPostgresTest {
 @BeforeAll static void setup(){dedicatedTargetOnly();}
 static Fixture funded(){var f=seed();admin.update("INSERT INTO credit.repayment_clearance VALUES(?,'NONE','CLEAR','TEST_FIXTURE')",f.contract());service(f).drawdown(request(f,600000,"fund"));return f;}
 static RepaymentService repayment(DataSource source,Fixture f,boolean permitted){var j=new JdbcTemplate(source);var m=new DataSourceTransactionManager(source);m.setValidateExistingTransaction(true);return new RepaymentService(new ContractRepository(j),new RepaymentRepository(j),()->f.member(),c->permitted,new TransactionTemplate(m));}
 static RepaymentRequest pay(Fixture f,long amount,String key){return new RepaymentRequest(f.contract(),BigDecimal.valueOf(amount),key);}
 @Test void partialFullAndRedraw(){var f=funded();var s=repayment(app,f,true);var r=s.repay(pay(f,1,"one"));assertThat(s.repay(pay(f,1,"one"))).isEqualTo(r);s.repay(pay(f,599999,"full"));totals(f,0,3);assertThat(admin.queryForObject("SELECT status FROM credit.loan_contract WHERE contract_id=?",String.class,f.contract())).isEqualTo("ACTIVE");service(f).drawdown(request(f,2,"again"));totals(f,2,4);}
 @Test void missingInterestConfirmationCannotBecomeNoDebt(){var f=funded();error(()->repayment(app,f,false).repay(pay(f,1,"unknown")),DrawdownError.REPAYMENT_CLEARANCE_REQUIRED);totals(f,600000,1);}
 @Test void afterDmlFailureRollsBackThenRetry(){var f=funded();error(()->repayment(new ProbeSource(app,Fault.AFTER_EXECUTE),f,true).repay(pay(f,100,"retry")),DrawdownError.TRANSACTION_TEMPORARILY_FAILED);totals(f,600000,1);repayment(app,f,true).repay(pay(f,100,"retry"));totals(f,599900,2);}
 @Test void commitResponseLossDoesNotDuplicateRepayment(){var f=funded();error(()->repayment(new ProbeSource(app,Fault.AFTER_COMMIT),f,true).repay(pay(f,100,"lost")),DrawdownError.TRANSACTION_OUTCOME_UNKNOWN);totals(f,599900,2);assertThat(repayment(app,f,false).repay(pay(f,100,"lost")).principalAfter()).isEqualByComparingTo("599900");totals(f,599900,2);}
}
