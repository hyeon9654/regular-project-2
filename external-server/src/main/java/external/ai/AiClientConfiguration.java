package external.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
public class AiClientConfiguration {
    // 거래 사전 검사(/predict)와 상태 확인(/health)이 공유하는 AI 전용 클라이언트다.
    @Bean
    RestClient aiClient(@Value("${ai.base-url:http://127.0.0.1:8000}") URI endpoint, SslBundles bundles) {
        String host = endpoint.getHost();
        if (host == null || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
                || endpoint.getRawFragment() != null) {
            throw new IllegalArgumentException("Invalid ai.base-url");
        }

        // 원장 호출과 동일하게 연결은 2초, 읽기는 5초로 제한한다.
        HttpClient.Builder transport = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER);
        if ("https".equalsIgnoreCase(endpoint.getScheme())) {
            // ai 번들로 외부 서버 인증서를 제시하고, Nginx 인증서의 CA와 호스트명을 검증한다.
            var tls = bundles.getBundle("ai").createSslContext();
            var parameters = tls.getDefaultSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            transport.sslContext(tls).sslParameters(parameters);
        } else if (!"http".equalsIgnoreCase(endpoint.getScheme())
                || !Set.of("127.0.0.1", "localhost", "[::1]").contains(host.toLowerCase(java.util.Locale.ROOT))) {
            // 평문 HTTP는 같은 호스트의 개발 및 테스트 호출에만 허용한다.
            throw new IllegalArgumentException("ai.base-url must use HTTPS or loopback HTTP");
        }

        var factory = new JdkClientHttpRequestFactory(transport.build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl(endpoint.toString()).requestFactory(factory).build();
    }
}
