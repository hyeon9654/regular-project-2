package com.bank.external.account;

import com.bank.external.account.dto.InternalAccountRequest;
import com.bank.external.account.dto.InternalAccountResponse;
import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.InternalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

// 서버2에 계좌 개설을 보내는 곳 (mTLS)
@Service
@RequiredArgsConstructor
class AccountSendService {

    private final RestClient internalClient;

    // 서버2에 계좌 추가 요청 (항상 201)
    InternalAccountResponse addAccount(InternalAccountRequest request) {   // addAccount = 계좌 추가
        InternalAccountResponse response;
        try {
            response = internalClient.post()
                    .uri("/internal/accounts")                       // 서버2 계좌 개설 주소
                    .body(request)                                   // DTO를 JSON으로 바꿔 보냄
                    .retrieve()                                      // 보내고 응답 받기 (4xx·5xx면 예외)
                    .body(InternalAccountResponse.class);            // 응답 JSON을 DTO로
        } catch (RestClientResponseException error) {               // 서버2가 4xx·5xx로 답함
            if (error.getStatusCode().isSameCodeAs(HttpStatus.SERVICE_UNAVAILABLE)) {
                throw new BusinessException(InternalErrorCode.LEDGER_DOWN);        // 503 (번호 겹침) → 잠시 후 다시
            }
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);      // 그 밖(404 등) → 502
        } catch (RestClientException error) {                       // 연결 실패·시간 초과
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);            // 503
        }
        if (response == null || response.accountNo() == null) {     // 답은 왔는데 내용이 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);      // 502
        }
        return response;
    }
}