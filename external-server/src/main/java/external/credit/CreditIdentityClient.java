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
    public enum Operation {
        MANDATES("CUSTOMER","GET","customer/contracts/%s/mandates"),BORROW_STATUS("CUSTOMER","GET","customer/contracts/%s/interest-credit-consent"),
        STAFF_CONTRACT("STAFF","GET","staff/contracts/%s"),STAFF_TRANSACTIONS("STAFF","GET","staff/contracts/%s/transactions"),STAFF_INVOICES("STAFF","GET","staff/contracts/%s/invoices"),STAFF_PAYMENTS("STAFF","GET","staff/contracts/%s/payments"),STAFF_EXTENSIONS("STAFF","GET","staff/contracts/%s/extensions"),STAFF_RATES("STAFF","GET","staff/contracts/%s/rates"),
        ANALYSIS_REQUEST("CUSTOMER","POST","customer/contracts/%s/analyses"), ANALYSIS_RESULT("CUSTOMER","GET","customer/analyses/%s"),
        PARTY("CUSTOMER","POST","customer/party"), CONTRACTS("CUSTOMER","GET","customer/contracts"),
        CONTRACT("CUSTOMER","GET","customer/contracts/%s"), INVOICES("CUSTOMER","GET","customer/contracts/%s/invoices"),
        PAYMENTS("CUSTOMER","GET","customer/contracts/%s/payments"), RATES("CUSTOMER","GET","customer/contracts/%s/rates"),
        DAILY_INTEREST("CUSTOMER","GET","customer/contracts/%s/daily-interest"), ANALYSES("CUSTOMER","GET","customer/contracts/%s/analyses"),TRANSACTIONS("CUSTOMER","GET","customer/contracts/%s/transactions"),
        APPLICATIONS("CUSTOMER","GET","customer/applications"), APPLY("CUSTOMER","POST","customer/applications"),
        APPLICATION("CUSTOMER","GET","customer/applications/%s"), REVIEWS("CUSTOMER","GET","customer/applications/%s/reviews"),
        STAFF_APPLICATIONS("STAFF","GET","staff/applications"), STAFF_APPLICATION("STAFF","GET","staff/applications/%s"),
        STAFF_REVIEWS("STAFF","GET","staff/applications/%s/reviews"), DECISION("STAFF","POST","staff/applications/%s/decision"),
        STAFF_CONTRACTS("STAFF","GET","staff/contracts"), DRAW("CUSTOMER","POST","customer/contracts/%s/drawdowns"),
        PAYMENT("CUSTOMER","POST","customer/contracts/%s/payments"), ACTIVATE("CUSTOMER","POST","customer/contracts/%s/activate"),
        OTP("CUSTOMER","POST","customer/contracts/%s/otp"),
        TERMS("CUSTOMER","GET","customer/applications/%s/terms"),
        CONSENT("CUSTOMER","POST","customer/applications/%s/consents"),
        CHALLENGE("CUSTOMER","POST","customer/applications/%s/otp/challenges"),
        VERIFY("CUSTOMER","POST","customer/applications/%s/otp/verify"),
        FUNDING_RESULT("CUSTOMER","GET","customer/funding/%s"),FUNDING_AUTHORIZED("CUSTOMER","POST","customer/funding/%s/authorized"),
        MANDATE("CUSTOMER","POST","customer/contracts/%s/mandates"),MANDATE_REGISTERED("CUSTOMER","POST","customer/contracts/%s/mandates/registered"),
        MANDATE_REVOKE("CUSTOMER","POST","customer/contracts/%s/mandates/revoke"),BORROW_CONSENT("CUSTOMER","POST","customer/contracts/%s/interest-credit-consent"),
        EXTENSIONS("CUSTOMER","GET","customer/contracts/%s/extensions"),REQUEST_EXTENSION("CUSTOMER","POST","customer/contracts/%s/extensions"),
        EXTENSION("CUSTOMER","GET","customer/extensions/%s"),EXTENSION_CONSENT("CUSTOMER","POST","customer/extensions/%s/consents"),
        EXTENSION_ISSUE("CUSTOMER","POST","customer/extensions/%s/otp/challenges"),EXTENSION_VERIFY("CUSTOMER","POST","customer/extensions/%s/otp/verify"),
        EXTENSION_APPLY("CUSTOMER","POST","customer/extensions/%s/apply"),CLOSURE("CUSTOMER","POST","customer/contracts/%s/closure"),EXTENSION_DECISION("STAFF","POST","staff/extensions/%s/decision"),FUNDING_RECOVER("STAFF","POST","staff/funding/%s/recover");
        final String kind,method,template;
        Operation(String kind,String method,String template){this.kind=kind;this.method=method;this.template=template;}
        String path(UUID id){if(template.contains("%s")&&id==null)throw new Failure(400,"INVALID_INPUT");return "/internal/fink/credit/"+(template.contains("%s")?template.formatted(id):template);}
    }
    public static final class Failure extends RuntimeException {
        final int status;final String code;
        /** 같은 이유 코드라도 확인한 사실에 맞게 서버1이 고른 안내 글 ( 없으면 코드의 기본 안내 ) */
        final String detail;
        public Failure(int status,String code){this(status,code,null);}
        public Failure(int status,String code,String detail){super("Credit identity unavailable");this.status=status;this.code=code;this.detail=detail;}
    }
    private final Environment env;private final ObjectProvider<SslBundles> bundles;private final JsonMapper json;
    public CreditIdentityClient(Environment env,ObjectProvider<SslBundles> bundles,JsonMapper json){this.env=env;this.bundles=bundles;this.json=json;}
    public Map<String,Object> resolve(Subject subject){
        Instant requestUpperBound=Instant.now().plusSeconds(30);
        Map<String,Object> result;
        Object value=exchange(subject,"POST","/internal/fink/identity",null);
        if(!(value instanceof Map<?,?>))throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");
        result=(Map<String,Object>)value;
        try {
            UUID.fromString(Objects.toString(result.get("identityId"),""));
            if(!subject.kind().equals(result.get("kind")))throw new IllegalArgumentException();
            var returnedExpiry=Instant.parse(Objects.toString(result.get("expiresAt"),""));
            if(returnedExpiry.isAfter(subject.tokenExpiresAt())||returnedExpiry.isAfter(requestUpperBound)||!returnedExpiry.isAfter(Instant.now()))throw new IllegalArgumentException();
            boolean staff=subject.kind().equals("STAFF"),leader=staff&&"TEAM_LEADER".equals(subject.grade());
            if(!(result.get("authorities") instanceof List<?> roles)||roles.isEmpty()||roles.stream().anyMatch(r->!Set.of("CREDIT_CUSTOMER","CREDIT_STAFF","CREDIT_APPROVER").contains(r))||
                (!staff&&!new HashSet<>(roles).equals(Set.of("CREDIT_CUSTOMER")))||(staff&&(!roles.contains("CREDIT_STAFF")||roles.contains("CREDIT_CUSTOMER")))||(!leader&&roles.contains("CREDIT_APPROVER")))throw new IllegalArgumentException();
            return result;
        } catch(Exception error){throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");}
    }
    public Object finance(Subject subject,Operation operation,UUID id,Map<String,Object> body){
        if(operation==null||!operation.kind.equals(subject.kind()))throw new Failure(403,"FORBIDDEN");
        if((operation==Operation.DECISION||operation==Operation.EXTENSION_DECISION||operation==Operation.FUNDING_RECOVER)&&!"TEAM_LEADER".equals(subject.grade()))throw new Failure(403,"FORBIDDEN");
        try{return exchange(subject,operation.method,operation.path(id),body);}
        catch(Failure failure){throw explain(subject,body,failure);}
    }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private CreditPlatformSnapshotService platform;
    /** 이용 제한으로 거절됐으면 어떤 제한인지 서버1이 확인한 사실로 안내한다. 코드와 상태는 바꾸지 않는다. */
    private Failure explain(Subject subject,Map<String,Object> body,Failure failure){
        if(!"PLATFORM_RESTRICTED".equals(failure.code)||platform==null)return failure;
        try{
            boolean customer=subject.kind().equals("CUSTOMER");
            var used=body!=null&&body.get("snapshot") instanceof CreditPlatformSnapshotService.Snapshot sent?sent:customer?platform.read(subject.id()):null;
            return new Failure(failure.status,failure.code,CreditFailureMessages.restriction(used,customer));
        }catch(RuntimeException unknown){return failure;}
    }
    private Object exchange(Subject subject,String method,String path,Map<String,Object> body){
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
            var request=HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(5))
                .header("X-Fink-Issuer","fink-server1").header("X-Fink-Audience","fink-credit").header("X-Fink-Subject",Long.toString(subject.id()))
                .header("X-Fink-Kind",subject.kind()).header("X-Fink-Verified-At",Long.toString(now.getEpochSecond())).header("X-Fink-Expires-At",Long.toString(expires.getEpochSecond()))
                .header("X-Fink-Capability",leader?"CREDIT_APPROVE":"NONE");
            if(staff)request.header("X-Fink-Staff-Grade",subject.grade());
            request.header("Content-Type","application/json").header(external.common.log.RequestInfo.TRACE_HEADER,external.common.log.RequestInfo.traceForCall());
            var publisher=body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
            var response=http.send(request.method(method,publisher).build(),info->new LimitedBody());
            final byte[] bytes=response.body();
            if(response.statusCode()!=200){
                int status=Set.of(400,401,403,404,409,422,503).contains(response.statusCode())?response.statusCode():503;
                // 미리 정한 거절 이유만 전달하고 , 그 밖의 원문( SQL , 외부 서비스 )은 전달하지 않는다
                throw new Failure(status,refusalCode(response.statusCode(),bytes));
            }
            return json.readValue(bytes,Object.class);
        }catch(Failure e){throw e;}catch(InterruptedException e){Thread.currentThread().interrupt();throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");}
        catch(Exception e){throw new Failure(503,"CREDIT_IDENTITY_UNAVAILABLE");}
    }
    /** 여신 서비스 오류 응답 { code , message } 에서 이유( code )만 읽고 , 전달해도 되는 이유가 아니면 하나로 묶는다 */
    String refusalCode(int status,byte[] body){
        String reason="";
        try{if(json.readValue(body,Object.class) instanceof Map<?,?> error)reason=Objects.toString(error.get("code"),"");}
        catch(Exception ignored){/* 읽을 수 없는 응답은 이유를 전달하지 않는다 */}
        return CreditFailureMessages.canRelay(status,reason)?reason:"CREDIT_UPSTREAM_REJECTED";
    }
    /** Bounded body with send() waiting for completion, so the request timeout covers body receipt too. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final java.util.concurrent.CompletableFuture<byte[]> result=new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;
        public java.util.concurrent.CompletionStage<byte[]> getBody(){return result;}
        public void onSubscribe(java.util.concurrent.Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<java.nio.ByteBuffer> buffers){
            for(var buffer:buffers){
                if((long)bytes.size()+buffer.remaining()>262144){subscription.cancel();result.completeExceptionally(new IllegalStateException("Credit response too large"));return;}
                byte[] block=new byte[buffer.remaining()];buffer.get(block);bytes.writeBytes(block);
            }
            subscription.request(1);
        }
        public void onError(Throwable e){result.completeExceptionally(e);}
        public void onComplete(){result.complete(bytes.toByteArray());}
    }
}
