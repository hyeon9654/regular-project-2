package external.credit;

import java.time.*;
import java.util.Map;
import external.employee.RoleRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** Reuses the existing server1 CUSTOMER/STAFF routes and JWT/cookie/CSRF filter chain unchanged. */
@RestController
public class CreditIdentityController {
    private final CreditIdentityClient client;private final RoleRepository roles;
    public CreditIdentityController(CreditIdentityClient client,RoleRepository roles){this.client=client;this.roles=roles;}
    @PostMapping("/api/customer/credit/identity") public Map<String,Object> customer(Authentication auth){return client.resolve(identity(auth,"CUSTOMER"));}
    @PostMapping("/api/staff/credit/identity") public Map<String,Object> staff(Authentication auth){return client.resolve(identity(auth,"STAFF"));}
    private CreditIdentityClient.Subject identity(Authentication auth,String expected){
        if(!(auth instanceof JwtAuthenticationToken token)||!auth.isAuthenticated())throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");
        var jwt=token.getToken();
        if(!expected.equals(jwt.getClaimAsString("role"))||auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_"+expected)))throw new CreditIdentityClient.Failure(403,"FORBIDDEN");
        final long id;try{String sub=jwt.getSubject();if(sub==null||!sub.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException();id=Long.parseLong(sub);}catch(Exception e){throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");}
        if(jwt.getExpiresAt()==null||!jwt.getExpiresAt().isAfter(Instant.now()))throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");
        String grade=null;
        if(expected.equals("STAFF")){
            try{var role=roles.findNowRole(id,LocalDateTime.now()).orElseThrow();
                if(!"팀장".equals(role.getRole())&&!"사원".equals(role.getRole()))throw new IllegalArgumentException();
                grade=role.isLeader()?"TEAM_LEADER":"STAFF_MEMBER";
            }catch(Exception e){throw new CreditIdentityClient.Failure(403,"FORBIDDEN");}
        }
        return new CreditIdentityClient.Subject(id,expected,grade,jwt.getExpiresAt());
    }
    @ExceptionHandler(CreditIdentityClient.Failure.class) ResponseEntity<Map<String,String>> failure(CreditIdentityClient.Failure error){return ResponseEntity.status(error.status).body(Map.of("code",error.code,"message","Credit identity request could not be completed"));}
}
