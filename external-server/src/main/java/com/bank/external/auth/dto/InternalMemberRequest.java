package com.bank.external.auth.dto;

import java.time.LocalDate;

// 서버2에 보내는 회원 추가 요청 (서버1 → 서버2 POST /internal/members)
public record InternalMemberRequest(
        String name,
        LocalDate birthDate,
        String phone,
        String email,          // 없으면 null
        String address
) {
    // 앱에서 받은 가입 요청에서 서버2에 보낼 칸만 골라 담기 (PIN, 기기는 서버1에만 저장)
    public static InternalMemberRequest from(SignupRequest request) {
        return new InternalMemberRequest(
                request.name(), request.birthDate(), request.phone(), request.email(), request.address());
    }
}
