package com.bank.external.account.dto;

// 서버2에 보내는 계좌 개설 요청
public record InternalAccountRequest(
        Long memberId,                            // 계좌 주인 회원 번호 (토큰에서 꺼냄)
        String passwordHash                       // 계좌 비밀번호 BCrypt 해시 (원래 4자리는 안 보냄)
) {
}