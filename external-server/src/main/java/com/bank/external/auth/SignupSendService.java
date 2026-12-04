package com.bank.external.auth;

import com.bank.external.auth.dto.InternalMemberRequest;
import com.bank.external.auth.dto.InternalMemberResponse;
import com.bank.external.common.exception.BusinessException;
import com.bank.external.common.exception.InternalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

// 서버2에 회원가입을 보내는 곳 (mTLS)
@Service
@RequiredArgsConstructor
class SignupSendService {

    private final RestClient internalClient;                         // 서버1 인증서로 서버2에 붙는 클라이언트 (InternalClientConfig)

    // 서버2에 회원 추가 요청 (새 회원 201, 같은 사람 재전송 200)
    InternalMemberResponse addMember(InternalMemberRequest request) {
        InternalMemberResponse response;
        try {
            response = internalClient.post()
                    .uri("/internal/members")
                    .body(request)                                   // DTO를 JSON으로 바꿔 보냄
                    .retrieve()                                      // 보내고 응답 받기 (4xx,5xx면 예외)
                    .body(InternalMemberResponse.class);             // 응답 JSON을 DTO로
        } catch (RestClientResponseException error) {               //  서버2가 4xx·5xx로 답함
            if (error.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
                throw new BusinessException(AuthErrorCode.ALREADY_SIGNED_UP);  // 409 → 이미 가입
            }
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);  // 그 밖 → 502
        } catch (RestClientException error) {                       //  연결 실패·시간 초과로 답을 못 받음
            throw new BusinessException(InternalErrorCode.LEDGER_DOWN);        // 503
        }
        if (response == null || response.memberId() == null) {      // 답은 왔는데 내용이 비었음
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
        }
        return response;
    }
}