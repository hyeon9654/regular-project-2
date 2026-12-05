package com.bank.external.auth;

import com.bank.external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 간편비밀번호 확인 (계좌 개설·이체 등에서 본인 확인할 때 씀)
@Service
@RequiredArgsConstructor
public class PinCheckService {

    private final CredentialRepository credentialRepository;
    private final PasswordEncoder passwordEncoder;

    // 이 회원의 PIN이 맞는지 확인 (틀리면 에러, 맞으면 그냥 끝)
    @Transactional(noRollbackFor = BusinessException.class)   // 에러가 나도 틀린 횟수는 저장
    public void checkPin(Long memberId, String pin) {
        CredentialEntity credential = credentialRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(AuthErrorCode.PIN_NOT_FOUND)); // credential 줄이 없으면 401

        if (credential.isLocked()) {                          // 이미 잠겼으면
            throw new BusinessException(AuthErrorCode.PIN_LOCKED);     // 423
        }

        if (!passwordEncoder.matches(pin, credential.getPinHash())) {  // PIN이 다르면
            credential.recordFailure();                       // 틀린 횟수 +1 (5번째면 잠김)
            if (credential.isLocked()) {                      // 방금 잠겼으면
                throw new BusinessException(AuthErrorCode.PIN_LOCKED); // 423
            }
            throw new BusinessException(AuthErrorCode.PIN_MISMATCH);   // 401
        }

        credential.resetFailures();                           // 맞았으니 틀린 횟수 0으로
    }
}