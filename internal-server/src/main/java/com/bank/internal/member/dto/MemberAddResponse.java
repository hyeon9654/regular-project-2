package com.bank.internal.member.dto;

// 회원 추가 응답 (서버2 → 서버1)
public record MemberAddResponse(
        Long memberId,
        String memberNo,
        boolean created                           // 새로 만들었으면 true, 이미 있던 회원이면 false
) {
}