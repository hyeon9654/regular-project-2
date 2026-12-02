package com.bank.external.otp;

import com.bank.external.otp.dto.OtpCheckRequest;
import com.bank.external.otp.dto.OtpSendRequest;
import com.bank.external.otp.dto.OtpSendResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth/customer/signup")
public class OtpController {

    private final OtpService otpService;

    @PostMapping("/otp")
    public OtpSendResponse sendOtp(@Valid @RequestBody OtpSendRequest request){
        LocalDateTime expiresAt = otpService.sendSignupOtp(request.phone());
        return new OtpSendResponse(expiresAt);
    }

    @PostMapping("/otp/check")
    public void checkOtp(@Valid @RequestBody OtpCheckRequest request){
        otpService.checkSignupOtp(request.phone(), request.code());
    }
}
