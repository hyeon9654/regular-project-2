package com.bank.internal.common.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.PARAMETER) // 매개변수에만
@Retention(RetentionPolicy.RUNTIME)
public @interface AuditTarget {
    String value();            //  대상 종류 (예: "계좌", "원장")
}
