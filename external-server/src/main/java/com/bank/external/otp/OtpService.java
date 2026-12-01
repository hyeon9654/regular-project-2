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
    private final OtpStore otpStore;

    public LocalDateTime sendSignupOtp(String phone){
        LocalDateTime now = LocalDateTime.now();

        // 1. 이미 가입된 번호면 거절
        if (memberRepository.existsByPhone(phone)){
            throw new BusinessException(OtpErrorCode.ALREADY_SIGNED_UP);
        }

        // 2. 30초 안에 다시 요청하면 거절
        if (!otpStore.startWait(phone)){
            throw new BusinessException(OtpErrorCode.RESEND_TOO_SOON);
        }
        return null;
    }
}
