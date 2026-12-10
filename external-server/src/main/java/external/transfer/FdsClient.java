package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.util.Map;

@Component
class FdsClient implements TransferRiskCheck {
    private final RestClient client;

    // /predict 호출에 사용할 인증서와 타임아웃은 AI 전용 클라이언트에서 설정한다.
    FdsClient(@Qualifier("aiClient") RestClient client) {
        this.client = client;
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
