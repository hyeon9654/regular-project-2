package external.credit;

import java.net.InetAddress;
import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Opt-in local dual listener: primary HTTPS requires mTLS; browser HTTP stays loopback-only. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="credit.local-http.enabled",havingValue="true")
public class CreditLocalTlsConfiguration {
    @Bean WebServerFactoryCustomizer<TomcatServletWebServerFactory> creditBrowserListener(Environment env){
        if(!"true".equals(env.getProperty("server.ssl.enabled")) || !"need".equals(env.getProperty("server.ssl.client-auth"))
            || env.getProperty("server.ssl.bundle","").isBlank() || !"127.0.0.1".equals(env.getProperty("server.address"))
            || !"none".equals(env.getProperty("server.forward-headers-strategy","none")))
            throw new IllegalStateException("Dedicated local mTLS primary listener required");
        int port=Integer.parseInt(env.getProperty("credit.local-http.port","8080"));
        if(port!=8080 || port==Integer.parseInt(env.getProperty("server.port","8080")))throw new IllegalStateException("Separate browser port required");
        return factory->{
            Connector http=new Connector(Http11NioProtocol.class.getName());http.setPort(port);http.setScheme("http");http.setSecure(false);
            try{((Http11NioProtocol)http.getProtocolHandler()).setAddress(InetAddress.getByName("127.0.0.1"));}
            catch(java.net.UnknownHostException e){throw new IllegalStateException(e);}
            factory.addAdditionalConnectors(http);
        };
    }
}
