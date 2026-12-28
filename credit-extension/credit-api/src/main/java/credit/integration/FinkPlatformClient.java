package credit.integration;

import credit.workflow.WorkflowFailure;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

/** Future server1 backchannel contract, disabled until its exact mTLS routes are approved. */
public final class FinkPlatformClient {
    private final Environment env;private final ObjectProvider<SslBundles> bundles;
    private final JsonMapper json=JsonMapper.builder().build();
    public FinkPlatformClient(Environment env,ObjectProvider<SslBundles> bundles){this.env=env;this.bundles=bundles;}
    public void requireSmsReady(){if(!"true".equals(env.getProperty("credit.platform.sms-enabled","false")))throw unavailable();client();}
    public Map<String,Object> snapshot(long subject){if(subject<=0)throw unavailable();return request("GET","/internal/credit-platform/customers/"+subject,null);}
    public Map<String,Object> fundingLookup(Map<String,Object> body){return request("POST","/internal/credit-platform/funding/lookup",body);}
    public Map<String,Object> fundingExecute(Map<String,Object> body){return request("POST","/internal/credit-platform/funding/execute",body);}
    public void extensionSms(long subject,UUID party,UUID extension,UUID conditions,UUID challenge,String code){
        requireSmsReady();var answer=request("POST","/internal/credit-platform/agreements/sms",Map.of("memberSubject",subject,"partyId",party.toString(),"applicationId",extension.toString(),"conditionsVersion",conditions.toString(),"challengeId",challenge.toString(),"purpose","FINK_CREDIT_EXTENSION","code",code));
        if(!challenge.toString().equals(answer.get("challengeId"))||!"ACCEPTED".equals(answer.get("deliveryState")))throw unavailable();
    }
    public void sms(long subject,UUID party,UUID application,UUID conditions,UUID challenge,String code){
        requireSmsReady();
        if(subject<=0)throw unavailable();
        var answer=request("POST","/internal/credit-platform/agreements/sms",Map.of("memberSubject",subject,"partyId",party.toString(),"applicationId",application.toString(),"conditionsVersion",conditions.toString(),"challengeId",challenge.toString(),"purpose","FINK_CREDIT_AGREEMENT","code",code));
        if(!challenge.toString().equals(answer.get("challengeId"))||!"ACCEPTED".equals(answer.get("deliveryState")))throw unavailable();
    }
    private HttpClient client(){
        if(!"true".equals(env.getProperty("credit.platform.enabled","false")))throw unavailable();
        try{var ssl=bundles.getIfAvailable();if(ssl==null)throw unavailable();return HttpClient.newBuilder().sslContext(ssl.getBundle(env.getProperty("credit.platform.client-bundle","credit-platform-client")).createSslContext()).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();}
        catch(Exception ignored){throw unavailable();}
    }
    private Map<String,Object> request(String method,String path,Map<String,Object> body){
        try{
            var http=client();URI base=URI.create(env.getProperty("credit.platform.url",""));
            if(!"https".equals(base.getScheme())||base.getHost()==null||base.getUserInfo()!=null||base.getQuery()!=null||base.getFragment()!=null||!(base.getPath().isEmpty()||base.getPath().equals("/")))throw unavailable();
            var publisher=body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
            var r=http.send(HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(5)).header("Content-Type","application/json").header(credit.common.log.RequestLogFilter.TRACE_HEADER,credit.common.log.RequestLogFilter.traceForCall()).method(method,publisher).build(),info->new LimitedBody());
            if(r.statusCode()!=200)throw unavailable();return json.readValue(r.body(),Map.class);
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw unavailable();}catch(Exception ignored){throw unavailable();}
    }
    static WorkflowFailure unavailable(){return new WorkflowFailure("PLATFORM_BACKCHANNEL_UNAVAILABLE",503);}
    static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        final java.util.concurrent.CompletableFuture<byte[]> done=new java.util.concurrent.CompletableFuture<>();
        final java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();java.util.concurrent.Flow.Subscription subscription;
        public java.util.concurrent.CompletionStage<byte[]> getBody(){return done;}
        public void onSubscribe(java.util.concurrent.Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<java.nio.ByteBuffer> buffers){for(var b:buffers){if((long)bytes.size()+b.remaining()>65536){subscription.cancel();done.completeExceptionally(unavailable());return;}byte[] block=new byte[b.remaining()];b.get(block);bytes.writeBytes(block);}subscription.request(1);}
        public void onError(Throwable error){done.completeExceptionally(error);}public void onComplete(){done.complete(bytes.toByteArray());}
    }
}
