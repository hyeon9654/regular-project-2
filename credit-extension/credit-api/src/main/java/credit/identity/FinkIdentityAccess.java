package credit.identity;

import java.time.Clock;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import credit.workflow.WorkflowFailure;

/** Reusable boundary for future integrated controllers; not connected to demo financial execution. */
public final class FinkIdentityAccess {
    private final FinkIdentityRepository repository;
    private final Clock clock;
    public FinkIdentityAccess(FinkIdentityRepository repository,Clock clock){this.repository=repository;this.clock=clock;}
    private FinkIdentity current(){
        var a=SecurityContextHolder.getContext().getAuthentication();
        if(a==null||!a.isAuthenticated()||!(a.getPrincipal() instanceof FinkIdentity identity)||!identity.expiresAt().isAfter(clock.instant()))throw new WorkflowFailure("UNAUTHORIZED",401);
        return identity;
    }
    public UUID customer(){var i=current();if(i.kind()!=FinkIdentity.Kind.CUSTOMER)throw new WorkflowFailure("FORBIDDEN",403);return repository.resolve(i);}
    public void requireCustomerOwner(UUID owner){if(!customer().equals(owner))throw new WorkflowFailure("FORBIDDEN",403);}
    public UUID approvingStaff(){var i=current();if(i.kind()!=FinkIdentity.Kind.STAFF||!i.mayApprove())throw new WorkflowFailure("FORBIDDEN",403);return repository.resolve(i);}
    public UUID staff(){var i=current();if(i.kind()!=FinkIdentity.Kind.STAFF)throw new WorkflowFailure("FORBIDDEN",403);return repository.resolve(i);}
    /** Verified request-scoped service identity, never populated from financial JSON. */
    public FinkIdentity identity(){return current();}
}
