package credit.workflow;

import java.util.*;
import org.springframework.security.core.context.SecurityContextHolder;

/** Identity comes only from authenticated SecurityContext and server-side configuration. */
public final class DemoActors {
    private final Map<String,UUID> identities;
    public DemoActors(Map<String,UUID> identities) { this.identities=Map.copyOf(identities); }
    public UUID require(String authority) {
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(auth==null || !auth.isAuthenticated() || !identities.containsKey(auth.getName())) throw new WorkflowFailure("UNAUTHORIZED",401);
        if(auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals(authority))) throw new WorkflowFailure("FORBIDDEN",403);
        return identities.get(auth.getName());
    }
}
