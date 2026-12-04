package com.bank.external.auth.dto;

// 서버2가 돌려준 회원 추가 응답
public record InternalMemberResponse(
        Long memberId,         // credential,device에 저장할 회원 번호
        String memberNo,
        boolean created
) {
}
