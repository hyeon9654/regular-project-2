package com.bank.internal.member.dto;

// 같은 사람인지 답 (서버2 → 서버1)
public record SamePersonResponse(
        boolean same                                                   // 이름·생년월일이 둘 다 같으면 true
) {
}