package com.bank.external.auth;

import com.bank.external.auth.dto.CustomerLoginRequest;
import com.bank.external.auth.dto.CustomerLoginResponse;
import com.bank.external.auth.dto.SignupRequest;
import com.bank.external.auth.dto.SignupResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth/customer")
public class CustomerAuthController {
    private final CustomerAuthService customerAuthService;
    private final SignupService signupService;

    @PostMapping("/login")
    public CustomerLoginResponse login(@Valid @RequestBody CustomerLoginRequest request){
        String accessToken = customerAuthService.login(request);
        return new CustomerLoginResponse(accessToken);
    }

    // 고객 회원가입 (성공하면 201 + 회원 코드)
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)          // 성공 응답 상태를 200 대신 201로
    public SignupResponse signup(@Valid @RequestBody SignupRequest request) {
        return signupService.signup(request);
    }
}
