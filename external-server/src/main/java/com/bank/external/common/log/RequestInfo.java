package com.bank.external.common.log;

import org.slf4j.MDC;

// 지금 요청의 요청번호,IP를 꺼내는 도우미 (값은 RequestLogFilter가 넣는다)
public final class RequestInfo {

    public static final String REQUEST_ID = "requestId"; // MDC 키: 요청 번호 (로그 패턴 %X{requestId}와 같은 이름)
    public static final String SOURCE_IP = "sourceIp";   // MDC 키: 보낸 IP

    private RequestInfo() {                              // 객체를 만들 일이 없으니 생성자를 막음
    }

    // 지금 요청의 요청 번호, 요청 밖(서버 시작 등) 이면 null
    public static String getRequestId(){
        return MDC.get(REQUEST_ID); // MDC.get: 지금 스레드의 메모장에서 값 꺼내기
    }

    // 지금 요청을 보낸 IP, 요청 밖이면 null
    public static String getSourceIp(){
        return MDC.get(SOURCE_IP); // 같은 메모장에서 IP 꺼내기
    }
}
