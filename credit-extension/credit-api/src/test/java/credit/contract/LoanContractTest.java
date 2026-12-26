package credit.contract;

import credit.contract.domain.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static credit.contract.ContractFixtures.*;
import static org.assertj.core.api.Assertions.*;

class LoanContractTest {
    private LoanContract terms(String limit, String principal, String rate, int day) {
        return contract(limit,principal,rate,day,ContractStatus.ACTIVE,LocalDate.of(2024,2,29),LocalDate.of(2025,2,28));
    }
    @Test void minimumAndMaximumApprovedLimits() {
        assertThat(terms("500000","0","0",1).agreedLimit()).isEqualByComparingTo("500000");
        assertThat(terms("30000000","0","0.12",28).agreedLimit()).isEqualByComparingTo("30000000");
    }
    @Test void rejectsOutOfRangeLimits() {
        for (String limit : new String[]{"499999","0","30000001"})
            assertThatThrownBy(() -> terms(limit,"0","0.05",15)).isInstanceOf(ContractViolation.class);
    }
    @Test void approvedLimitUsesHundredThousandStep() {
        assertThatThrownBy(() -> terms("550000","0","0.05",15)).hasMessage("INVALID_LIMIT_STEP");
    }
    @Test void rejectsFractionalWonInsteadOfRounding() {
        assertThatThrownBy(() -> terms("500000.1","0","0.05",15)).hasMessage("FRACTIONAL_WON_AMOUNT");
        assertThatThrownBy(() -> active("1.1")).hasMessage("FRACTIONAL_WON_AMOUNT");
    }
    @Test void principalIsNonNegativeAndCannotExceedLimit() {
        assertThatThrownBy(() -> active("-1")).hasMessage("INVALID_WON_AMOUNT");
        assertThatThrownBy(() -> active("500001")).hasMessage("PRINCIPAL_EXCEEDS_LIMIT");
    }
    @Test void exactRemainingLimitAndPrincipalZeroDoesNotClose() {
        assertThat(active("123456").availableLimit()).isEqualByComparingTo("376544");
        assertThat(active("500000").availableLimit()).isEqualByComparingTo("0");
        assertThat(active("0").status()).isEqualTo(ContractStatus.ACTIVE);
        assertThat(active("1").usedPrincipal()).isEqualByComparingTo("1"); // no minimum draw invented
    }
    @Test void rateIsDecimalRatioWithApprovedBoundsAndNoSilentRounding() {
        for (String rate : new String[]{"-0.0001","0.120000000001","12","0.0123456789012"})
            assertThatThrownBy(() -> terms("500000","0",rate,15)).isInstanceOf(ContractViolation.class);
        assertThat(terms("500000","0","0.12",15).annualRate()).isEqualByComparingTo("0.12");
    }
    @Test void paymentDayOneToTwentyEight() {
        for (int day : new int[]{0,29,31})
            assertThatThrownBy(() -> terms("500000","0","0.05",day)).hasMessage("INVALID_PAYMENT_DAY");
    }
    @Test void leapDayAndMonthEndAreCalendarYears() {
        assertThat(active("0").maturityDate()).isEqualTo(LocalDate.of(2025,2,28));
        for (LocalDate start : new LocalDate[]{LocalDate.of(2025,1,31),LocalDate.of(2023,2,28),LocalDate.of(2023,12,31)})
            assertThat(contract("500000","0","0.05",15,ContractStatus.ACTIVE,start,start.plusYears(1)).maturityDate())
                    .isEqualTo(start.plusYears(1));
    }
    @Test void rejectsSameEarlierOrNonAnnualMaturity() {
        LocalDate start=LocalDate.of(2024,2,29);
        for (LocalDate end : new LocalDate[]{start,start.minusDays(1),start.plusDays(365),start.plusYears(2)}) {
            if (end.equals(start.plusYears(1))) continue;
            assertThatThrownBy(() -> contract("500000","0","0.05",15,ContractStatus.ACTIVE,start,end))
                    .hasMessage("INVALID_CONTRACT_TERM");
        }
    }
    @Test void transitionGraphAndExplicitClosureAreSeparateFromZeroBalance() {
        LoanContract closed=active("0").transitionTo(ContractStatus.CLOSED,NOW.plusSeconds(1));
        assertThat(closed.version()).isEqualTo(1);
        assertThatThrownBy(() -> closed.transitionTo(ContractStatus.ACTIVE,NOW.plusSeconds(2)))
                .hasMessage("INVALID_CONTRACT_TRANSITION");
        assertThatThrownBy(() -> active("1").transitionTo(ContractStatus.CLOSED,NOW.plusSeconds(1)))
                .hasMessage("NON_ACTIVE_PRINCIPAL");
        assertThatThrownBy(() -> active("0").transitionTo(ContractStatus.AGREEMENT_PENDING,NOW.plusSeconds(1)))
                .hasMessage("INVALID_CONTRACT_TRANSITION");
    }
    @Test void pendingCannotSkipToClosed() {
        LoanContract pending=contract("500000","0","0.05",15,ContractStatus.AGREEMENT_PENDING,
                LocalDate.of(2024,2,29),LocalDate.of(2025,2,28));
        assertThat(pending.transitionTo(ContractStatus.ACTIVE,NOW).status()).isEqualTo(ContractStatus.ACTIVE);
        assertThatThrownBy(() -> pending.transitionTo(ContractStatus.CLOSED,NOW)).hasMessage("INVALID_CONTRACT_TRANSITION");
    }
    @Test void invalidIdentityAndRevisionAreRejected() {
        LoanContract c=active("0");
        assertThatThrownBy(() -> new LoanContract(null,c.memberId(),c.principalLedgerAccountId(),c.agreedLimit(),c.usedPrincipal(),
                c.status(),c.startDate(),c.maturityDate(),c.annualRate(),c.paymentDay(),NOW,NOW,0)).hasMessage("CONTRACT_IDENTITY_REQUIRED");
        assertThatThrownBy(() -> c.transitionTo(ContractStatus.CLOSED,NOW.minusSeconds(1))).hasMessage("INVALID_CONTRACT_REVISION");
    }
    private EligibilityObservation clear(LoanContract c) {
        return new EligibilityObservation(c.memberId(),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR,
                EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION,NOW,EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR);
    }
    @Test void activeAndRemainingLimitDoNotBypassUnknownRestrictions() {
        LoanContract c=active("0"); Clock clock=Clock.fixed(NOW,ZoneOffset.UTC);
        assertThat(DrawdownEligibility.assess(c,null,clock)).isEqualTo(DrawdownEligibility.Decision.RESTRICTION_OR_UNKNOWN);
        assertThat(DrawdownEligibility.assess(c,clear(c),clock)).isEqualTo(DrawdownEligibility.Decision.ELIGIBLE_PREREQUISITES);
        for (EligibilityObservation.State state : new EligibilityObservation.State[]{EligibilityObservation.State.RESTRICTED,EligibilityObservation.State.UNKNOWN}) {
            assertThat(DrawdownEligibility.assess(c,new EligibilityObservation(c.memberId(),state,EligibilityObservation.State.CLEAR,
                    EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION,NOW,EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR),clock))
                    .isEqualTo(DrawdownEligibility.Decision.RESTRICTION_OR_UNKNOWN);
            assertThat(DrawdownEligibility.assess(c,new EligibilityObservation(c.memberId(),EligibilityObservation.State.CLEAR,state,
                    EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION,NOW,EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR),clock))
                    .isEqualTo(DrawdownEligibility.Decision.RESTRICTION_OR_UNKNOWN);
        }
    }
    @Test void staleUnverifiedWrongCustomerOrFutureObservationCannotPermitDrawdown() {
        LoanContract c=active("0"); Clock clock=Clock.fixed(NOW,ZoneOffset.UTC);
        for (EligibilityObservation observation : new EligibilityObservation[]{
                new EligibilityObservation(c.memberId(),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR,
                        EligibilityObservation.Verification.UNKNOWN,NOW.minusSeconds(1),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR),
                new EligibilityObservation(UUID.randomUUID(),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR,
                        EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION,NOW,EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR),
                new EligibilityObservation(c.memberId(),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR,
                        EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION,NOW.plusSeconds(1),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR)})
            assertThat(DrawdownEligibility.assess(c,observation,clock)).isEqualTo(DrawdownEligibility.Decision.RESTRICTION_OR_UNKNOWN);
    }
    @Test void seoulMaturityBoundaryBlocksEvenWithClearEvidence() {
        LoanContract c=active("0");
        Clock before=Clock.fixed(Instant.parse("2025-02-27T14:59:59Z"),ZoneOffset.UTC);
        Clock at=Clock.fixed(Instant.parse("2025-02-27T15:00:00Z"),ZoneOffset.UTC);
        assertThat(DrawdownEligibility.assess(c,new EligibilityObservation(c.memberId(),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR,EligibilityObservation.Verification.CURRENT_FOR_THIS_EVALUATION,before.instant(),EligibilityObservation.State.CLEAR,EligibilityObservation.State.CLEAR),before)).isEqualTo(DrawdownEligibility.Decision.ELIGIBLE_PREREQUISITES);
        assertThat(DrawdownEligibility.assess(c,clear(c),at)).isEqualTo(DrawdownEligibility.Decision.OUTSIDE_TERM);
    }
}
