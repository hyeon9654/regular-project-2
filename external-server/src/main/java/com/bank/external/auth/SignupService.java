package com.bank.external.auth;

import com.bank.external.auth.dto.InternalMemberRequest;
import com.bank.external.auth.dto.InternalMemberResponse;
import com.bank.external.auth.dto.SignupRequest;
import com.bank.external.auth.dto.SignupResponse;
import com.bank.external.common.exception.BusinessException;
import com.bank.external.otp.OtpStore;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

// 고객 회원가입 (문자 인증 확인 → 서버2에 회원 추가 → DB1에 PIN·기기 저장)
@Service
@RequiredArgsConstructor
class SignupService {

    private final OtpStore otpStore;
    private final DeviceRepository deviceRepository;
    private final PasswordEncoder passwordEncoder;
    private final SignupSendService signupSendService;
    private final SignupSaver signupSaver;

    // 회원가입 (서버2를 부르므로 @Transactional을 붙이지 않음, 저장은 SignupSaver가 묶음)
    public SignupResponse signup(SignupRequest request) {
        if (!otpStore.isDone(request.phone())) {                          // 문자 인증을 안 했거나 10분 지남
            throw new BusinessException(AuthErrorCode.OTP_NOT_DONE);
        }
        if (deviceRepository.existsByDeviceUuid(request.deviceUuid())) {  // 다른 회원이 쓰는 기기
            throw new BusinessException(AuthErrorCode.DEVICE_TAKEN);
        }
        String pinHash = passwordEncoder.encode(request.pin());          // PasswordEncoder: PIN을 BCrypt 해시로 (원래 값은 저장 안 함)

        InternalMemberResponse member = signupSendService.addMember(InternalMemberRequest.from(request)); // 서버2에 회원 추가
        signupSaver.save(member.memberId(), pinHash, request.deviceUuid());                              // DB1에 PIN·기기 저장

        otpStore.deleteDone(request.phone());                            // 문자 인증 완료 표시는 한 번만 쓰도록 지움
        return new SignupResponse(member.memberNo());
    }
}
