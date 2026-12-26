package external.credit;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Optional and lazy: no configuration, TLS bundle lookup or network I/O during startup. */
@Component
public class CreditIdentityClient {
    public record Subject(long id,String kind,String grade,Instant tokenExpiresAt) {}
    public static final class Failure extends RuntimeException {
        final int status;final String code;
        public Failure(int status,String code){super("Credit identity unavailable");this.status=status;this.code=code;}
    }
    private final Environment env;private final ObjectProvider<SslBundles> bundles;private final JsonMapper json;
    public CreditIdentityClient(Environment env,ObjectProvider<SslBundles> bundles,JsonMapper json){this.env=env;this.bundles=bundles;this.json=json;}
    public Map<String,Object> resolve(Subject subject){
        if(!"true".equals(env.getProperty("credit.identity.enabled","false")))throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
        try{
            var now=Instant.now();var expires=subject.tokenExpiresAt().isBefore(now.plusSeconds(30))?subject.tokenExpiresAt():now.plusSeconds(30);
            if(subject.id()<=0||!expires.isAfter(now)||!Set.of("CUSTOMER","STAFF").contains(subject.kind()))throw new Failure(401,"UNAUTHORIZED");
            boolean staff=subject.kind().equals("STAFF"),leader=staff&&"TEAM_LEADER".equals(subject.grade());
            if(staff&&!Set.of("TEAM_LEADER","STAFF_MEMBER").contains(subject.grade()))throw new Failure(403,"FORBIDDEN");
            URI base=URI.create(env.getProperty("credit.identity.url",""));
            if(!"https".equals(base.getScheme())||base.getHost()==null||base.getUserInfo()!=null||base.getQuery()!=null||base.getFragment()!=null||!(base.getPath().isEmpty()||base.getPath().equals("/")))throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
            var ssl=bundles.getIfAvailable();if(ssl==null)throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
            var http=HttpClient.newBuilder().sslContext(ssl.getBundle("internal").createSslContext()).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
            var request=HttpRequest.newBuilder(base.resolve("/internal/fink/identity")).timeout(Duration.ofSeconds(5))
                .header("X-Fink-Issuer","fink-server1").header("X-Fink-Audience","fink-credit").header("X-Fink-Subject",Long.toString(subject.id()))
                .header("X-Fink-Kind",subject.kind()).header("X-Fink-Verified-At",Long.toString(now.getEpochSecond())).header("X-Fink-Expires-At",Long.toString(expires.getEpochSecond()))
                .header("X-Fink-Capability",leader?"CREDIT_APPROVE":"NONE");
            if(staff)request.header("X-Fink-Staff-Grade",subject.grade());
            var response=http.send(request.POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()!=200||response.body().length()>16384)throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
            Map<String,Object> result=json.readValue(response.body(),Map.class);
            UUID.fromString(Objects.toString(result.get("identityId"),""));
            if(!subject.kind().equals(result.get("kind")))throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
            var returnedExpiry=Instant.parse(Objects.toString(result.get("expiresAt"),""));
            if(returnedExpiry.isAfter(expires)||!returnedExpiry.isAfter(Instant.now()))throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
            if(!(result.get("authorities") instanceof List<?> roles)||roles.isEmpty()||roles.stream().anyMatch(r->!Set.of("CREDIT_CUSTOMER","CREDIT_STAFF","CREDIT_APPROVER").contains(r))||
                (!staff&&!new HashSet<>(roles).equals(Set.of("CREDIT_CUSTOMER")))||(staff&&(!roles.contains("CREDIT_STAFF")||roles.contains("CREDIT_CUSTOMER")))||(!leader&&roles.contains("CREDIT_APPROVER")))throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
            return result;
        }catch(Failure e){throw e;}catch(InterruptedException e){Thread.currentThread().interrupt();throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");}
        catch(Exception e){throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");}
    }
}
