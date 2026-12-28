package internal.ledger;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/** 여신 요청 한 건에 로그 한 줄을 남긴다. 서버1이 넘긴 추적번호를 이어 써서 서버1·여신 서비스 로그와 맞춰 본다.
 * 계좌·회원 번호가 든 주소, 본문, 비밀번호는 남기지 않는다. 추적번호는 금융 거래의 요청번호(멱등성)와 다른 값이다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name = "fink.ledger.credit.enabled", havingValue = "true")
public class CreditTraceFilter extends OncePerRequestFilter {
    static final String TRACE_HEADER = "X-Fink-Trace-Id";
    private static final String CREDIT_PATH = "/internal/ledger/credit/";
    private static final Pattern TRACE = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Pattern ACTION = Pattern.compile("(execute|lookup|authorizations|mandates|mandates/revoke)");
    private static final Logger LOG = LoggerFactory.getLogger(CreditTraceFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(CREDIT_PATH);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String handed = request.getHeader(TRACE_HEADER);
        String trace = handed != null && TRACE.matcher(handed).matches() ? handed : UUID.randomUUID().toString();
        String rest = request.getRequestURI().substring(CREDIT_PATH.length());
        String action = ACTION.matcher(rest).matches() ? rest : rest.startsWith("accounts/") ? "account-state" : "other";
        MDC.put("requestId", trace);
        response.setHeader("X-Request-Id", trace);
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            LOG.info("credit_bank_request method={} action={} status={} timeMs={} requestId={}", request.getMethod(), action,
                    response.getStatus(), (System.nanoTime() - start) / 1_000_000, trace);
            MDC.remove("requestId");
        }
    }
}
