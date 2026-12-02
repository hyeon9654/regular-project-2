package com.bank.external.common.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)             // 메서드에만 붙일 수 있다 (어노테이션을 붙일 수 있는 곳을 정함)
@Retention(RetentionPolicy.RUNTIME)     // 서버가 실행되는 동안에도 남아 있게 한다
public @interface Audit {               // @interface = 새 어노테이션을 만든다는 뜻
    String value();                     // 행위 이름 (예: "계좌 동결"). 기본값이 없어서 붙일 때 꼭 적어야 함
}
