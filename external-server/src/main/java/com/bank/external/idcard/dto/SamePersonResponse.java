package com.bank.external.idcard.dto;

// 같은 사람인지 답 (서버2 → 서버1)
public record SamePersonResponse(
        Boolean same
) {
}