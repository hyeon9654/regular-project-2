package com.bank.external.otp;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.member.MemberRepository;
import com.bank.external.sms.SmsSender;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class OtpService {

    private final MemberRepository memberRepository;
    private final OtpStore otpStore;
    private final PasswordEncoder passwordEncoder;
    private final SmsSender smsSender; // 솔라피 문자 보내기
    private static final SecureRandom RANDOM = new SecureRandom(); // 맞히기 어려운 난수 만드는 라이브러리
    private static final int MAX_FAILS = 5; // 최대 틀린 횟수

    // 회원가입 인증번호 문자 보내기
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
        // 3. 6자리 번호 만들기
        String code = makeCode();

        // 4. 번호 해시로 바꾸기
        String hash = passwordEncoder.encode(code); // BCrypt 해시

        // 5. Redis에 저장
        otpStore.saveCode(phone, hash);

        // 6. 문자 보내기
        smsSender.send(phone, "[FINK] 인증번호 " + code + " (3분 안에 입력해 주세요)");

        return now.plus(OtpStore.CODE_TIME); // 지금+3분
    }

    // 회원가입 인증번호 확인
    public void verifySignupOtp(String phone, String code){
        String hash = otpStore.findCode(phone);
        // 1. 저장된 해시 꺼내기
        if (hash == null){
            throw new BusinessException(OtpErrorCode.CODE_NOT_FOUND);
        }
        // 2. 인증 실패 5번 이상인지 확인
        if (otpStore.getFails(phone) >= MAX_FAILS){
            throw new BusinessException(OtpErrorCode.TOO_MANY_FAILS);
        }

        // 3. 번호 틀리면 틀린 횟수 1+
        if (!passwordEncoder.matches(code, hash)){
            long fails = otpStore.addFail(phone);
            if (fails >= MAX_FAILS){ // +1 하고 5번 이상인지 확인
                throw new BusinessException(OtpErrorCode.TOO_MANY_FAILS);
            }
            throw new BusinessException(OtpErrorCode.CODE_WRONG);
        }
        // 4. 맞으면 번호 지우기
        otpStore.deleteCode(phone);

        // 5. 인증완료 표시 남기기(10분짜리), 10분안에 회원가입완료하기
        otpStore.markDone(phone);
    }



    // 000000 ~ 999999 중 하나의 6자리 만들기
    private String makeCode(){
        int number = RANDOM.nextInt(1_000_000);
        return String.format("%06d", number); // 6자리 꽉차게 ex) f000234
    }
}
