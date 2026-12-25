package external.transfer;

import external.common.exception.BusinessException;
import external.queue.QueueAnswerException;
import external.queue.QueueReply;
import external.transfer.dto.LedgerResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

// 이체 비밀번호는 인증된 서버2 HTTPS 요청에만 전달한다.
@Component
@ConditionalOnProperty(name = "fink.ledger.transfer-mtls.enabled", havingValue = "true")
class LedgerTransferHttpClient {
    private final URI endpoint;
    private final HttpClient http;
    private final JsonMapper json;

    LedgerTransferHttpClient(@Value("${internal.url}") String url, SslBundles bundles, JsonMapper json) {
        URI base = URI.create(url);
        if (!"https".equals(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null
                || base.getQuery() != null || base.getFragment() != null) {
            throw new IllegalStateException("내부 이체에는 서버2 HTTPS 주소가 필요합니다");
        }
        endpoint = base.resolve("/internal/ledger/transfers");
        this.json = json;
        http = HttpClient.newBuilder().sslContext(bundles.getBundle("internal").createSslContext())
                .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    LedgerResult post(Long member, Object payload) {
        try {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .header("X-Ledger-Member", member.toString())
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var reply = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (reply.statusCode() == 200) return json.readValue(reply.body(), LedgerResult.class);
            String code = json.readTree(reply.body()).path("code").asString();
            throw new QueueAnswerException(new QueueReply(reply.statusCode(), code, null, null));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        } catch (IOException | tools.jackson.core.JacksonException error) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }
}
