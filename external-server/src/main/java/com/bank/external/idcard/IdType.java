package com.bank.external.idcard;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 신분증 종류 (앱이 M13 탭에서 고른 값)
@Getter
@RequiredArgsConstructor
public enum IdType {
    RESIDENT("주민등록증"),                                           // 주민등록증 (이름·생년월일)
    DRIVER("운전면허증");                                             // 운전면허증 (이름·생년월일·발급일자)

    private final String title;                                       // 신분증 위쪽 제목 글자 (사진 속에 있는지 확인용)
}