package external.common.log;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Slf4j
public class RequestLogFilter extends OncePerRequestFilter { // OncePerRequestFilter: 요청 하나에 딱 한 번만 도는 필터
    private static final String HEADER = "X-Request-Id"; // 응답에 요청 번호를 담아 줄 헤더 이름

    // 요청 로그 한 줄을 파일에 쓰기 (요청 번호와 IP는 메모장(MDC)에서 자동으로 들어감)
    private void writeLog(HttpServletRequest request, int statusCode, int timeMs) {
        LoginPerson person = LoginPerson.findNow();              // 지금 로그인한 사람 (없으면 둘 다 null)

        log.atInfo()                                             // INFO 로그 한 줄 만들기 시작
                .addKeyValue("httpMethod", request.getMethod())  // addKeyValue: JSON에 칸 하나 더하기 (GET, POST)
                .addKeyValue("path", request.getRequestURI())    // 주소 (? 뒤는 빠짐)
                .addKeyValue("statusCode", statusCode)           // 응답 코드 (200, 401 ...)
                .addKeyValue("timeMs", timeMs)                   // 걸린 시간 (ms)
                .addKeyValue("memberId", person.memberId())      // 고객 번호 (고객이 아니면 null)
                .addKeyValue("employeeId", person.employeeId())  // 직원 번호 (직원이 아니면 null)
                .log("요청 로그");                                // 여기서 진짜로 씀
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        // 여신 서비스가 mTLS 로 서버1 내부 주소를 부를 때만 넘겨받은 추적번호를 이어 쓴다 ( 브라우저가 보낸 값은 쓰지 않는다 )
        boolean fromCredit = request.isSecure() && request.getRequestURI().startsWith("/internal/credit-platform/");
        String handed = fromCredit ? request.getHeader(RequestInfo.TRACE_HEADER) : null;
        String requestId = RequestInfo.isTrace(handed) ? handed : UUID.randomUUID().toString();
        String sourceIp = request.getRemoteAddr();

        MDC.put(RequestInfo.REQUEST_ID, requestId); // 메모장에 requestId: a1b2c3d4-... 라고 적기
        MDC.put(RequestInfo.SOURCE_IP,sourceIp);    // 메모장에 "sourceIp: 보낸 IP" 적기
        response.setHeader(HEADER, requestId);      // 응답 헤더에 "X-Request-Id: 요청 번호" 담기

        long start = System.currentTimeMillis(); // 시작 시각(ms)
        try {
            // 다음 필터/컨트롤러로 넘김 -> 보안필터(토근검사), 컨트롤러, 서비스, 응답코드결정 등등 안쪽 일 다 끝나면 finally로
            chain.doFilter(request, response);
        } finally {
            int timeMs = (int) (System.currentTimeMillis() - start); // 걸린 시간
            writeLog(request, response.getStatus(), timeMs);         // 파일에 한 줄 쓰기

            MDC.remove(RequestInfo.REQUEST_ID); // 메모장 지우기 (안 지우면  다음 요청에 섞임)
            MDC.remove(RequestInfo.SOURCE_IP);
        }
    }
}
