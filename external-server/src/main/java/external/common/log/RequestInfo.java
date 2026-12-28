package external.common.log;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

// 지금 요청의 요청번호,IP를 꺼내는 도우미 (값은 RequestLogFilter가 넣는다)
public final class RequestInfo {

    public static final String REQUEST_ID = "requestId"; // MDC 키: 요청 번호 (로그 패턴 %X{requestId}와 같은 이름)
    public static final String SOURCE_IP = "sourceIp";   // MDC 키: 보낸 IP

    // 서버끼리 추적번호를 넘기는 헤더 ( 금융 거래의 멱등성 요청번호와는 다른 값이다 )
    public static final String TRACE_HEADER = "X-Fink-Trace-Id";
    private static final Pattern TRACE = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    // 우리 서버가 만든 모양( UUID )일 때만 추적번호로 인정한다 ( 로그에 다른 글자가 섞이지 않게 )
    public static boolean isTrace(String value) {
        return value != null && TRACE.matcher(value).matches();
    }

    // 다른 서버로 보내는 요청에 붙일 추적번호 , 요청 밖이면 새로 만든다
    public static String traceForCall() {
        String now = getRequestId();
        return isTrace(now) ? now : UUID.randomUUID().toString();
    }

    // 화면에 보여 줄 추적번호 ( 앞 8자리 , 로그에서 이 글자로 찾을 수 있다 )
    public static String shortTrace() {
        String now = getRequestId();
        return isTrace(now) ? now.substring(0, 8) : "";
    }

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
