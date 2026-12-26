package credit.identity;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.*;
import java.security.cert.X509Certificate;
import javax.naming.ldap.LdapName;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Servlet TLS evidence only. Never trust forwarded certificate or browser identity headers alone. */
public final class FinkBridgeFilter extends OncePerRequestFilter {
    private final Clock clock;
    private final boolean approvalEnabled;
    public FinkBridgeFilter(Clock clock,boolean approvalEnabled){this.clock=clock;this.approvalEnabled=approvalEnabled;}
    private static String header(HttpServletRequest r,String name){
        var values=r.getHeaders(name);
        if(values==null||!values.hasMoreElements())throw new IllegalArgumentException();
        var v=values.nextElement();if(values.hasMoreElements()||v==null||v.length()>100)throw new IllegalArgumentException();return v;
    }
    public FinkIdentity verify(HttpServletRequest r){
        try{
            if(!r.isSecure() || r.getHeader("Authorization")!=null || r.getHeader("Cookie")!=null)throw new IllegalArgumentException();
            Object evidence=r.getAttribute("jakarta.servlet.request.X509Certificate");
            if(!(evidence instanceof X509Certificate[] chain)||chain.length==0)throw new IllegalArgumentException();
            var cert=chain[0];cert.checkValidity(java.util.Date.from(clock.instant()));
            var cns=new LdapName(cert.getSubjectX500Principal().getName()).getRdns().stream().filter(x->x.getType().equalsIgnoreCase("CN")).toList();
            if(cns.size()!=1 || !"external-server".equals(cns.get(0).getValue().toString()))throw new IllegalArgumentException();
            if(!"fink-server1".equals(header(r,"X-Fink-Issuer"))||!"fink-credit".equals(header(r,"X-Fink-Audience")))throw new IllegalArgumentException();
            String subject=header(r,"X-Fink-Subject");if(!subject.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException();
            var kind=FinkIdentity.Kind.valueOf(header(r,"X-Fink-Kind"));
            var issued=Instant.ofEpochSecond(Long.parseLong(header(r,"X-Fink-Verified-At")));
            var expires=Instant.ofEpochSecond(Long.parseLong(header(r,"X-Fink-Expires-At")));
            var now=clock.instant();
            if(issued.isAfter(now)||!expires.isAfter(now)||!expires.isAfter(issued)||expires.isAfter(issued.plusSeconds(30)))throw new IllegalArgumentException();
            var capability=header(r,"X-Fink-Capability");
            if(!capability.equals("NONE")&&!capability.equals("CREDIT_APPROVE"))throw new IllegalArgumentException();
            boolean requested=capability.equals("CREDIT_APPROVE");
            boolean leader=false;
            if(kind==FinkIdentity.Kind.STAFF){
                var grade=header(r,"X-Fink-Staff-Grade");
                if(!grade.equals("TEAM_LEADER")&&!grade.equals("STAFF_MEMBER"))throw new IllegalArgumentException();
                leader=grade.equals("TEAM_LEADER");
            }else if(r.getHeader("X-Fink-Staff-Grade")!=null)throw new IllegalArgumentException();
            if(requested && (!leader || !approvalEnabled))throw new IllegalArgumentException();
            return new FinkIdentity(Long.parseLong(subject),kind,requested,expires);
        }catch(Exception e){throw new IllegalArgumentException("Trusted Fink identity rejected");}
    }
    @Override protected void doFilterInternal(HttpServletRequest r,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        final FinkIdentity identity;
        try{identity=verify(r);}catch(IllegalArgumentException e){response.setStatus(401);response.setContentType("application/json;charset=UTF-8");response.getWriter().write("{\"code\":\"UNAUTHORIZED\",\"message\":\"Trusted service authentication required\"}");return;}
        var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(identity,null,identity.authorities().stream().map(SimpleGrantedAuthority::new).toList()));
        SecurityContextHolder.setContext(context);
        try{chain.doFilter(r,response);}finally{SecurityContextHolder.clearContext();}
    }
}
