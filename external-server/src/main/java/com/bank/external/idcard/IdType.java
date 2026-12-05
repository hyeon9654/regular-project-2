package com.bank.external.idcard;

// 신분증 종류 (앱이 M13 탭에서 고른 값)
public enum IdType {
    RESIDENT,                                                          // 주민등록증 (이름·생년월일)
    DRIVER                                                             // 운전면허증 (이름·생년월일·발급일자)
}