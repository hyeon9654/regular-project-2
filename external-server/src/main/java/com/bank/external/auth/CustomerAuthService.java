package com.bank.external.auth;

import com.bank.external.auth.dto.CustomerLoginRequest;
import com.bank.external.common.exception.BusinessException;
import com.bank.external.security.TokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.parameters.P;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;


@Service
@RequiredArgsConstructor

public class CustomerAuthService {
    private final DeviceRepository deviceRepository;
    private final TokenService tokenService;
    private final PinCheckService pinCheckService;

    // 고객 로그인 (기기 확인 → PIN 확인 → 토큰)
    public String login(CustomerLoginRequest request) {
        DeviceEntity device = deviceRepository.findByDeviceUuid(request.deviceUuid())
                .orElseThrow(() -> new BusinessException(AuthErrorCode.DEVICE_NOT_REGISTERED)); // 1. 등록 안 된 기기면 401

        Long memberId = device.getMemberId();                     // 기기 주인의 회원 번호

        pinCheckService.checkPin(memberId, request.pin());        // 2. PIN 확인 (틀림 401, 잠김 423, 틀린 횟수 저장까지)

        return tokenService.createAccessToken(memberId, "CUSTOMER"); // 3. 통과하면 토큰 발급
    }
}
