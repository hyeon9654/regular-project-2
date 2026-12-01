package com.bank.external.otp;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.member.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class OtpService {

    private final MemberRepository memberRepository;

    @Transactional
    public LocalDateTime sendSignupOtp(String phone){
        LocalDateTime now = LocalDateTime.now();

        // 1. 이미 가입된 번호면 거절
        if (memberRepository.existsByPhone(phone)){
            throw new BusinessException(OtpErrorCode.ALREADY_SIGNED_UP);
        }

        return null;
    }
}
