package com.bank.external.auth;

import com.bank.external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// DB1에 가입 정보(간편비밀번호, 기기) 저장
@Service
@RequiredArgsConstructor
class SignupSaver {

    private final CredentialRepository credentialRepository;
    private final DeviceRepository deviceRepository;

    // 간편비밀번호와 기기를 함께 저장 (둘 다 되거나 둘 다 안 됨)
    @Transactional
    public void save(Long memberId, String pinHash, String deviceUuid) {
        if (credentialRepository.existsById(memberId)) {                    //
            throw new BusinessException(AuthErrorCode.ALREADY_SIGNED_UP);   // 이미 가입을 끝낸 회원 -> 409
        }
        credentialRepository.save(new CredentialEntity(memberId, pinHash));
        deviceRepository.save(new DeviceEntity(memberId, deviceUuid));
    }
}
