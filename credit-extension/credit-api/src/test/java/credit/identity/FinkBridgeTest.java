package credit.identity;

import credit.config.FinkBridgeConfiguration;
import java.time.*;
import java.security.cert.X509Certificate;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** TLS evidence is mocked here; no actual handshake, Fink JWT, staff DB or PostgreSQL is exercised. */
class FinkBridgeTest {
    final Instant now=Instant.parse("2026-12-27T01:00:00Z");
    final Clock clock=Clock.fixed(now,ZoneOffset.UTC);
    MockHttpServletRequest request(String kind,String subject,String capability)throws Exception{
        var r=new MockHttpServletRequest("POST","/internal/fink/identity");r.setSecure(true);
        var cert=mock(X509Certificate.class);when(cert.getSubjectX500Principal()).thenReturn(new X500Principal("CN=external-server,O=Fink"));
        r.setAttribute("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert});
        r.addHeader("X-Fink-Issuer","fink-server1");r.addHeader("X-Fink-Audience","fink-credit");
        r.addHeader("X-Fink-Kind",kind);r.addHeader("X-Fink-Subject",subject);r.addHeader("X-Fink-Capability",capability);
        if(kind.equals("STAFF"))r.addHeader("X-Fink-Staff-Grade","STAFF_MEMBER");
        r.addHeader("X-Fink-Verified-At",now.minusSeconds(1).getEpochSecond());r.addHeader("X-Fink-Expires-At",now.plusSeconds(20).getEpochSecond());return r;
    }
    void replace(MockHttpServletRequest r,String key,Object value){r.removeHeader(key);r.addHeader(key,value);}
    @Test void noCertificateAndHeaderSpoofRejected()throws Exception{
        var r=request("CUSTOMER","1","NONE");r.removeAttribute("jakarta.servlet.request.X509Certificate");
        r.addHeader("X-Forwarded-Client-Cert","CN=external-server");
        assertThrows(IllegalArgumentException.class,()->new FinkBridgeFilter(clock,false).verify(r));
    }
    @Test void cleartextOrBasicOrBrowserCookieRejected()throws Exception{
        var filter=new FinkBridgeFilter(clock,false);
        for(String type:new String[]{"http","basic","cookie"}){
            var r=request("CUSTOMER","1","NONE");
            if(type.equals("http"))r.setSecure(false);if(type.equals("basic"))r.addHeader("Authorization","Basic fixture");if(type.equals("cookie"))r.addHeader("Cookie","fixture=true");
            assertThrows(IllegalArgumentException.class,()->filter.verify(r));
        }
    }
    @Test void wrongCertificateRejected()throws Exception{
        var r=request("CUSTOMER","1","NONE");var cert=mock(X509Certificate.class);when(cert.getSubjectX500Principal()).thenReturn(new X500Principal("CN=other-service"));r.setAttribute("jakarta.servlet.request.X509Certificate",new X509Certificate[]{cert});
        assertThrows(IllegalArgumentException.class,()->new FinkBridgeFilter(clock,false).verify(r));
    }
    @Test void expiredFutureOrOverlongContextRejected()throws Exception{
        var filter=new FinkBridgeFilter(clock,false);
        var expired=request("CUSTOMER","1","NONE");replace(expired,"X-Fink-Expires-At",now.getEpochSecond());assertThrows(IllegalArgumentException.class,()->filter.verify(expired));
        var future=request("CUSTOMER","1","NONE");replace(future,"X-Fink-Verified-At",now.plusSeconds(1).getEpochSecond());assertThrows(IllegalArgumentException.class,()->filter.verify(future));
        var longContext=request("CUSTOMER","1","NONE");replace(longContext,"X-Fink-Expires-At",now.plusSeconds(31).getEpochSecond());assertThrows(IllegalArgumentException.class,()->filter.verify(longContext));
    }
    @Test void namespaceKindAndSubjectValidated()throws Exception{
        var filter=new FinkBridgeFilter(clock,false);
        for(var pair:new String[][]{{"X-Fink-Issuer","other"},{"X-Fink-Audience","other"},{"X-Fink-Kind","ADMIN"},{"X-Fink-Subject","0"},{"X-Fink-Subject","9223372036854775808"}}){var r=request("CUSTOMER","1","NONE");replace(r,pair[0],pair[1]);assertThrows(IllegalArgumentException.class,()->filter.verify(r));}
        var duplicate=request("CUSTOMER","1","NONE");duplicate.addHeader("X-Fink-Subject","2");assertThrows(IllegalArgumentException.class,()->filter.verify(duplicate));
    }
    @Test void customerCannotBecomeApproverAndStaffHasNoDefaultApproval()throws Exception{
        var enabled=new FinkBridgeFilter(clock,true);assertThrows(IllegalArgumentException.class,()->enabled.verify(request("CUSTOMER","1","CREDIT_APPROVE")));
        var disabled=new FinkBridgeFilter(clock,false);assertThrows(IllegalArgumentException.class,()->disabled.verify(request("STAFF","1","CREDIT_APPROVE")));
        assertEquals(java.util.Set.of("CREDIT_STAFF"),disabled.verify(request("STAFF","1","NONE")).authorities());
        assertThrows(IllegalArgumentException.class,()->enabled.verify(request("STAFF","1","CREDIT_APPROVE")));
        var leader=request("STAFF","1","CREDIT_APPROVE");replace(leader,"X-Fink-Staff-Grade","TEAM_LEADER");
        assertTrue(enabled.verify(leader).authorities().contains("CREDIT_APPROVER"));
    }
    @Test void repeatedAuthenticationAndAccountSwitchNeverRetainContext()throws Exception{
        var filter=new FinkBridgeFilter(clock,false);
        for(String subject:new String[]{"7","7","8"}){
            filter.doFilter(request("CUSTOMER",subject,"NONE"),new MockHttpServletResponse(),(req,res)->{
                var identity=(FinkIdentity)SecurityContextHolder.getContext().getAuthentication().getPrincipal();assertEquals(Long.parseLong(subject),identity.subject());
            });
            assertNull(SecurityContextHolder.getContext().getAuthentication());
        }
    }
    @Test void invalidFilterNeverInvokesDownstream()throws Exception{
        var response=new MockHttpServletResponse();new FinkBridgeFilter(clock,false).doFilter(new MockHttpServletRequest("POST","/internal/fink/identity"),response,(r,s)->fail("unauthenticated call"));assertEquals(401,response.getStatus());assertTrue(response.getContentAsString().contains("UNAUTHORIZED"));
    }
    MockEnvironment environment(){
        var e=new MockEnvironment();e.setActiveProfiles("fink-bridge");return e.withProperty("credit.bridge.enabled","true").withProperty("server.ssl.enabled","true").withProperty("server.ssl.client-auth","need").withProperty("server.ssl.bundle","fink-bridge").withProperty("credit.infrastructure-enabled","true").withProperty("credit.database-enabled","true");
    }
    @Test void missingTlsAndMixedTestProfilesFailClosed(){
        FinkBridgeConfiguration.validate(environment());
        for(String key:new String[]{"credit.bridge.enabled","server.ssl.enabled","server.ssl.client-auth","server.ssl.bundle","credit.database-enabled"}){
            var e=environment().withProperty(key,"");assertThrows(IllegalStateException.class,()->FinkBridgeConfiguration.validate(e));
        }
        var mixed=environment();mixed.setActiveProfiles("fink-bridge","local-demo");assertThrows(IllegalStateException.class,()->FinkBridgeConfiguration.validate(mixed));
    }
}
