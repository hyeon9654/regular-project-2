package com.bank.external.auth.dto;

// 회원가입 응답 (서버1 → 앱)
public record SignupResponse(
        String memberNo                           // 회원 코드
) {
}