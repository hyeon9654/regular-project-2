package credit.identity;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import credit.workflow.WorkflowFailure;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FinkIdentityAccessTest {
    final Instant now=Instant.parse("2026-12-27T01:00:00Z");
    final FinkIdentityRepository repository=mock(FinkIdentityRepository.class);
    final FinkIdentityAccess access=new FinkIdentityAccess(repository,Clock.fixed(now,ZoneOffset.UTC));
    void login(FinkIdentity i){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(i,null,java.util.List.of()));}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void noAuthenticationOrExpiredRejected(){
        assertEquals(401,assertThrows(WorkflowFailure.class,()->access.customer()).status());
        login(new FinkIdentity(1,FinkIdentity.Kind.CUSTOMER,false,now));
        assertEquals(401,assertThrows(WorkflowFailure.class,()->access.customer()).status());verifyNoInteractions(repository);
    }
    @Test void ownerCheckAndStableMappingOnRelogin(){
        var i=new FinkIdentity(7,FinkIdentity.Kind.CUSTOMER,false,now.plusSeconds(20));var id=UUID.randomUUID();when(repository.resolve(i)).thenReturn(id);
        login(i);access.requireCustomerOwner(id);assertEquals(403,assertThrows(WorkflowFailure.class,()->access.requireCustomerOwner(UUID.randomUUID())).status());
        SecurityContextHolder.clearContext();login(i);assertEquals(id,access.customer());
    }
    @Test void roleMixingAndUnprivilegedStaffDenied(){
        login(new FinkIdentity(7,FinkIdentity.Kind.CUSTOMER,false,now.plusSeconds(20)));assertEquals(403,assertThrows(WorkflowFailure.class,()->access.approvingStaff()).status());
        login(new FinkIdentity(7,FinkIdentity.Kind.STAFF,false,now.plusSeconds(20)));assertEquals(403,assertThrows(WorkflowFailure.class,()->access.approvingStaff()).status());assertEquals(403,assertThrows(WorkflowFailure.class,()->access.customer()).status());verifyNoInteractions(repository);
    }
    @Test void accountSwitchUsesNewMapping(){
        var a=new FinkIdentity(7,FinkIdentity.Kind.CUSTOMER,false,now.plusSeconds(20));var b=new FinkIdentity(8,FinkIdentity.Kind.CUSTOMER,false,now.plusSeconds(20));var aid=UUID.randomUUID();var bid=UUID.randomUUID();when(repository.resolve(a)).thenReturn(aid);when(repository.resolve(b)).thenReturn(bid);
        login(a);assertEquals(aid,access.customer());login(b);assertEquals(bid,access.customer());assertEquals(403,assertThrows(WorkflowFailure.class,()->access.requireCustomerOwner(aid)).status());
    }
}
