package com.bank.external.idcard;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.InternalErrorCode;
import com.bank.external.idcard.dto.SamePersonRequest;
import com.bank.external.idcard.dto.SamePersonResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

// 서버2에 같은 사람인지 묻는 곳 (mTLS)
@Service
@RequiredArgsConstructor
class SamePersonSendService {

    private final RestClient internalClient;                           // 서버2용 클라이언트 (서버1 인증서를 내밂)

    // 신분증 값이 이 회원과 같은 사람인지 (같으면 true)
    boolean check(Long memberId, IdCardInfo info) {
        SamePersonResponse response;
        try {
            response = internalClient.post()
                    .uri("/internal/members/{memberId}/same-person", memberId)  // {memberId} 자리에 값이 들어감
                    .body(SamePersonRequest.from(info))                // 이름·생년월일만 보냄
                    .retrieve()                                        // 보내고 받기 (4xx·5xx면 예외)
                    .body(SamePersonResponse.class);                   // 응답 JSON → DTO
        } catch (RestClientResponseException error) {                 // 서버2가 4xx·5xx로 답함 (404 없는 회원 등)
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        } catch (RestClientException error) {                         // 연결 실패·시간 초과
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);        // 503
        }
        if (response == null || response.same() == null) {            // 답은 왔는데 칸이 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 502
        }
        return response.same();
    }
}