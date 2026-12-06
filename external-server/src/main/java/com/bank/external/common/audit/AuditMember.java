package com.bank.external.common.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.PARAMETER)  // 매개변수에만 붙인다
@Retention(RetentionPolicy.RUNTIME) // 서버가 도는 동안에도 남아 있어야 Aspect가 읽을 수 있다
public @interface AuditMember { // 이 매개변수 값이 "대상 고객 번호"라는 표시
}
