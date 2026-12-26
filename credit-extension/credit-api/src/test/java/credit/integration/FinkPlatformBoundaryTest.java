package credit.integration;
import java.time.*;
import java.util.*;
import credit.workflow.WorkflowFailure;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FinkPlatformBoundaryTest {
 final Instant now=Instant.parse("2026-12-27T00:00:00Z");final UUID party=UUID.randomUUID();
 FinkPlatformBoundary.Evidence evidence(UUID owner,Instant time,String source,FinkPlatformBoundary.State state){return new FinkPlatformBoundary.Evidence(owner,7,"ACTIVE",state,state,state,state,time,source);}
 @Test void unconfiguredDependenciesNeverAllowDrawOrSmsOrFunds(){
  var boundary=new FinkPlatformBoundary(FinkPlatformBoundary.unconfiguredReader(),Clock.fixed(now,ZoneOffset.UTC));assertEquals(503,assertThrows(WorkflowFailure.class,()->boundary.requireDrawEligibility(party,7)).status());
  assertThrows(WorkflowFailure.class,()->FinkPlatformBoundary.unconfiguredSms().send(party,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID()));
  assertThrows(WorkflowFailure.class,()->FinkPlatformBoundary.unconfiguredFunding().lookup(UUID.randomUUID()));
 }
 @Test void freshCompleteMatchingObservationOnly(){
  var e=evidence(party,now.minusSeconds(59),"FINK_LIVE",FinkPlatformBoundary.State.CLEAR);assertEquals(e,new FinkPlatformBoundary((p,a)->e,Clock.fixed(now,ZoneOffset.UTC)).requireDrawEligibility(party,7));
 }
 @Test void expiredFutureFixtureUnknownAndWrongOwnerDenied(){
  for(var e:List.of(evidence(party,now.minusSeconds(60),"FINK_LIVE",FinkPlatformBoundary.State.CLEAR),evidence(party,now.plusSeconds(1),"FINK_LIVE",FinkPlatformBoundary.State.CLEAR),evidence(party,now,"TEST_FIXTURE",FinkPlatformBoundary.State.CLEAR),evidence(UUID.randomUUID(),now,"FINK_LIVE",FinkPlatformBoundary.State.CLEAR),evidence(party,now,"FINK_LIVE",FinkPlatformBoundary.State.UNKNOWN),evidence(party,now,"FINK_LIVE",FinkPlatformBoundary.State.RESTRICTED))){
   assertThrows(WorkflowFailure.class,()->new FinkPlatformBoundary((p,a)->e,Clock.fixed(now,ZoneOffset.UTC)).requireDrawEligibility(party,7));
  }
 }
 @Test void repaymentAllowsKnownDebtRestrictionsButNotFrozenFunds(){
  var e=new FinkPlatformBoundary.Evidence(party,7,"ACTIVE",FinkPlatformBoundary.State.RESTRICTED,FinkPlatformBoundary.State.CLEAR,FinkPlatformBoundary.State.RESTRICTED,FinkPlatformBoundary.State.RESTRICTED,now,"FINK_LIVE");
  assertEquals(e,new FinkPlatformBoundary((p,a)->e,Clock.fixed(now,ZoneOffset.UTC)).requireRepaymentFunds(party,7));
  assertThrows(WorkflowFailure.class,()->new FinkPlatformBoundary((p,a)->evidence(party,now,"FINK_LIVE",FinkPlatformBoundary.State.RESTRICTED),Clock.fixed(now,ZoneOffset.UTC)).requireRepaymentFunds(party,7));
 }
 @Test void closedAndDifferentAccountCannotBeUsed(){
  var e=new FinkPlatformBoundary.Evidence(party,7,"CLOSED",FinkPlatformBoundary.State.CLEAR,FinkPlatformBoundary.State.CLEAR,FinkPlatformBoundary.State.CLEAR,FinkPlatformBoundary.State.CLEAR,now,"FINK_LIVE");
  assertThrows(WorkflowFailure.class,()->new FinkPlatformBoundary((p,a)->e,Clock.fixed(now,ZoneOffset.UTC)).requireRepaymentFunds(party,7));
  assertThrows(WorkflowFailure.class,()->new FinkPlatformBoundary((p,a)->evidence(party,now,"FINK_LIVE",FinkPlatformBoundary.State.CLEAR),Clock.fixed(now,ZoneOffset.UTC)).requireDrawEligibility(party,8));
 }
}
