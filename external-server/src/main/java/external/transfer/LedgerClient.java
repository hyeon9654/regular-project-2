package external.transfer;

import external.common.exception.BusinessException;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.LedgerResult;
import lombok.Getter;
import lombok.Setter;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

// 설정에 지정한 서버만 호출하고 리다이렉트를 따라가지 않는다.
public class LedgerClient {
    private final RestClient http;

    public LedgerClient(String baseUrl, String credential) {
        URI endpoint = ledgerEndpoint(baseUrl);
        if (credential == null || credential.isBlank() || credential.length() < 32) {
            throw new IllegalArgumentException("원장 전용 서비스 인증 정보를 확인하세요");
        }
        HttpClient transport = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofSeconds(5));
        http = RestClient.builder().baseUrl(endpoint.getScheme() + "://" + endpoint.getRawAuthority())
                .requestFactory(factory)
                .defaultHeaders(headers -> headers.setBasicAuth("fink-external", credential)).build();
    }

    private static URI ledgerEndpoint(String baseUrl) {
        URI uri;
        try {
            uri = URI.create(baseUrl == null ? "" : baseUrl);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("원장 서버 주소 형식을 확인하세요");
        }
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        boolean loopbackHttp = "http".equalsIgnoreCase(uri.getScheme()) && "127.0.0.1".equals(uri.getHost());
        String path = uri.getRawPath();
        if ((!https && !loopbackHttp) || uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > 65535
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (path != null && !path.isEmpty() && !"/".equals(path))) {
            throw new IllegalArgumentException("원장 서버 주소에는 HTTPS 또는 로컬 루프백 HTTP의 호스트와 포트만 지정하세요");
        }
        return uri;
    }

    public String post(Long member, TransferCreateRequest request) {
        LedgerResult result;
        try {
            ResponseEntity<LedgerResult> response = http.post().uri("/internal/ledger/transfers")
                    .header("X-Fink-Member", member.toString()).contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().toEntity(LedgerResult.class);
            if (response.getStatusCode().value() != 200) {
                throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
            }
            result = response.getBody();
        } catch (RestClientResponseException error) {
            throw translate(error);
        } catch (RestClientException error) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        // 서버2의 처리 결과가 방금 보낸 거래와 일치하는지 검사한다. expected는 비교용 표시 금액이다.
        boolean transfer = TransferEntity.TRANSFER.equals(request.getRequestType());
        String type = transfer ? "이체출금" : request.getRequestType();
        BigDecimal expected = request.getAmount();
        if (!TransferEntity.DEPOSIT.equals(type)) {
            expected = expected.negate();
        }
        if (result == null || result.getEntryId() == null || result.getEntryId() <= 0
                || result.getBalanceAfter() == null || result.getBalanceAfter().signum() < 0
                || result.getOccurredAt() == null || !request.getRequestNo().equals(result.getRequestNo())
                || !request.getAccountId().equals(result.getAccountId()) || !type.equals(result.getEntryType())
                || result.getAmount() == null || expected.compareTo(result.getAmount()) != 0
                || !validNumber(result.getTxNo())
                || (transfer && (!validNumber(result.getRecipientTxNo()) || result.getTxNo().equals(result.getRecipientTxNo())))
                || (!transfer && result.getRecipientTxNo() != null)) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return result.getTxNo();
    }

    private boolean validNumber(String value) {
        return value != null && !value.isBlank() && value.length() <= 30;
    }

    public LedgerResult balance(Long member, Long accountId) {
        try {
            LedgerResult row = http.get().uri("/internal/ledger/accounts/{id}/balance", accountId)
                    .header("X-Fink-Member", member.toString()).retrieve().body(LedgerResult.class);
            requireAccount(accountId, row, true);
            return row;
        } catch (RestClientResponseException error) {
            throw translate(error);
        } catch (RestClientException error) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }

    public List<LedgerResult> history(Long member, Long accountId, Long before, int size) {
        String path = "/internal/ledger/accounts/{id}/entries?size=" + size;
        if (before != null) {
            path += "&beforeEntryId=" + before;
        }
        try {
            LedgerResult[] rows = http.get().uri(path, accountId).header("X-Fink-Member", member.toString())
                    .retrieve().body(LedgerResult[].class);
            if (rows == null || rows.length > size) {
                throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
            }
            for (LedgerResult row : rows) {
                requireAccount(accountId, row, false);
            }
            return Arrays.asList(rows);
        } catch (RestClientResponseException error) {
            throw translate(error);
        } catch (RestClientException error) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }

    private void requireAccount(Long accountId, LedgerResult row, boolean allowEmptyBalance) {
        if (row == null || !accountId.equals(row.getAccountId()) || row.getBalanceAfter() == null
                || (!validNumber(row.getTxNo()) && !(allowEmptyBalance && isEmptyBalance(row)))) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }

    private boolean isEmptyBalance(LedgerResult row) {
        return row.getBalanceAfter().signum() == 0 && row.getTxNo() == null && row.getEntryId() == null
                && row.getRequestNo() == null && row.getRecipientTxNo() == null && row.getEntryType() == null
                && row.getAmount() == null && row.getOccurredAt() == null;
    }

    private BusinessException translate(RestClientResponseException error) {
        ErrorBody body;
        try {
            body = error.getResponseBodyAs(ErrorBody.class);
        } catch (RuntimeException unreadable) {
            return new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        if (body != null && body.getCode() != null) {
            int status = error.getStatusCode().value();
            if (status == 404 && "NOT_FOUND".equals(body.getCode())) {
                return new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
            }
            if (status == 400 && "INVALID_INPUT".equals(body.getCode())) {
                return new BusinessException(TransferErrorCode.LEDGER_INVALID_INPUT);
            }
            if (status == 403 && "DEPOSIT_NOT_APPROVED".equals(body.getCode())) {
                return new BusinessException(TransferErrorCode.DEPOSIT_NOT_APPROVED);
            }
            if (status == 409 && "REQUEST_CONFLICT".equals(body.getCode())) {
                return new BusinessException(TransferErrorCode.REQUEST_CONFLICT);
            }
            if (status == 409 && List.of("INSUFFICIENT_FUNDS", "INVALID_BALANCE", "WITHDRAWAL_RESTRICTED",
                    "TRANSFER_RESTRICTED").contains(body.getCode())) {
                return new BusinessException(TransferErrorCode.valueOf(body.getCode()));
            }
        }
        return new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
    }

    @Getter
    @Setter
    public static class ErrorBody {
        private String code;
    }
}
