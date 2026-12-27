package credit.identity;

import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;

@RestController @Profile("fink-bridge")
public final class FinkIdentityController {
    private final FinkIdentityRepository repository;
    public FinkIdentityController(FinkIdentityRepository repository){this.repository=repository;}
    @PostMapping("/internal/fink/identity") public Map<String,Object> resolve(Authentication authentication){
        var identity=(FinkIdentity)authentication.getPrincipal();
        return Map.of("identityId",repository.resolve(identity),"kind",identity.kind(),"authorities",identity.authorities(),"expiresAt",identity.expiresAt());
    }
}
