package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

@Component
class FdsClient implements TransferRiskCheck {
    private final RestClient client;

    FdsClient(@Value("${ai.base-url:http://127.0.0.1:8000}") String baseUrl) {
        // AI 전용 클라이언트에는 원장 인증서나 고객 인증 헤더를 연결하지 않는다.
        HttpClient transport = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Override
    public void requireApproval(TransferCreateRequest request) {
        ResponseEntity<JsonNode> response;
        try {
            response = client.post().uri("/predict").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("requestNo", request.getRequestNo(),
                            "amount", request.getAmount().toBigIntegerExact()))
                    .retrieve().toEntity(JsonNode.class);
        } catch (RestClientException error) {
            throw new BusinessException(TransferErrorCode.FDS_UNAVAILABLE);
        }

        JsonNode body = response.getBody();
        if (response.getStatusCode().value() == 200 && body != null && body.isObject()
                && body.path("requestNo").isString()
                && request.getRequestNo().equals(body.path("requestNo").asString())
                && body.path("status").isString()
                && "not_evaluated".equals(body.path("status").asString())
                && body.path("riskScore").isNull()) {
            throw new BusinessException(TransferErrorCode.FDS_PENDING);
        }

        // 승인 상태와 승인 기준이 확정되기 전에는 어떤 다른 응답도 원장 쓰기를 허가하지 않는다.
        throw new BusinessException(TransferErrorCode.FDS_UNAVAILABLE);
    }
}
