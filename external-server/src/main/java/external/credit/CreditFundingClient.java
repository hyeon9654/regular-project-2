package external.credit;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ssl.SslBundles;
import tools.jackson.databind.json.JsonMapper;

/** Lazy fixed-route bank transport. Missing configuration does not affect existing startup. */
@Component
public class CreditFundingClient {
 private final Environment env;private final ObjectProvider<SslBundles> bundles;private final JsonMapper json;
 public CreditFundingClient(Environment env,ObjectProvider<SslBundles> bundles,JsonMapper json){this.env=env;this.bundles=bundles;this.json=json;}
 public boolean enabled(){return "true".equals(env.getProperty("credit.funding.enabled","false"));}
 public Map<String,Object> state(long member,long account){if(member<=0||account<=0)throw failure();return call("GET","/internal/ledger/credit/accounts/"+member+"/"+account+"/state",null);}
 public Map<String,Object> execute(Map<String,Object> body){return call("POST","/internal/ledger/credit/execute",body);}
 public Map<String,Object> lookup(Map<String,Object> body){return call("POST","/internal/ledger/credit/lookup",body);}
 public Map<String,Object> authorize(Map<String,Object> body){return call("POST","/internal/ledger/credit/authorizations",body);}
 public Map<String,Object> mandate(Map<String,Object> body){return call("POST","/internal/ledger/credit/mandates",body);}
 public Map<String,Object> revoke(Map<String,Object> body){return call("POST","/internal/ledger/credit/mandates/revoke",body);}
 private Map<String,Object> call(String method,String path,Map<String,Object> body){
  if(!enabled())throw failure();
  try{
   var base=URI.create(env.getProperty("internal.url",""));if(!"https".equals(base.getScheme())||base.getHost()==null||base.getUserInfo()!=null||base.getQuery()!=null||base.getFragment()!=null||!(base.getPath().isEmpty()||base.getPath().equals("/")))throw failure();
   var ssl=bundles.getIfAvailable();if(ssl==null)throw failure();
   var http=HttpClient.newBuilder().sslContext(ssl.getBundle("internal").createSslContext()).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
   var publisher=body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
   var reply=http.send(HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(5)).header("Content-Type","application/json").header(external.common.log.RequestInfo.TRACE_HEADER,external.common.log.RequestInfo.traceForCall()).method(method,publisher).build(),info->new Limited());
   if(reply.statusCode()!=200){
    if(Set.of(400,403,409,423).contains(reply.statusCode())){
     var error=json.readValue(reply.body(),Map.class);String code=Objects.toString(error.get("code"),"");
     if(Set.of("ACCOUNT_PASSWORD_REQUIRED","ACCOUNT_PASSWORD_MISMATCH","ACCOUNT_PASSWORD_LOCKED","INSUFFICIENT_FUNDS","WITHDRAWAL_RESTRICTED","INVALID_INPUT","REQUEST_CONFLICT").contains(code))throw new CreditIdentityClient.Failure(reply.statusCode(),code);
    }throw failure();
   }return json.readValue(reply.body(),Map.class);
  }catch(CreditIdentityClient.Failure e){throw e;}catch(InterruptedException e){Thread.currentThread().interrupt();throw failure();}catch(Exception ignored){throw failure();}
 }
 static CreditIdentityClient.Failure failure(){return new CreditIdentityClient.Failure(503,"CREDIT_BANK_UNCONFIRMED");}
 static final class Limited implements HttpResponse.BodySubscriber<byte[]> {
  final java.util.concurrent.CompletableFuture<byte[]> result=new java.util.concurrent.CompletableFuture<>();final java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();java.util.concurrent.Flow.Subscription subscription;
  public java.util.concurrent.CompletionStage<byte[]> getBody(){return result;}
  public void onSubscribe(java.util.concurrent.Flow.Subscription s){subscription=s;s.request(1);}
  public void onNext(List<java.nio.ByteBuffer> blocks){for(var b:blocks){if(bytes.size()+b.remaining()>65536){subscription.cancel();result.completeExceptionally(failure());return;}byte[] a=new byte[b.remaining()];b.get(a);bytes.writeBytes(a);}subscription.request(1);}
  public void onError(Throwable e){result.completeExceptionally(e);}public void onComplete(){result.complete(bytes.toByteArray());}
 }
}
