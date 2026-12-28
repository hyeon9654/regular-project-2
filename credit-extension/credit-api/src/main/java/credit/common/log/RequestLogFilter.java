package credit.common.log;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {
    /** Log correlation only. It is never the idempotency key of a financial request. */
    public static final String TRACE_HEADER = "X-Fink-Trace-Id";
    private static final Pattern TRACE = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);
    public static String traceForCall() {
        String now = MDC.get("requestId");
        return now != null && TRACE.matcher(now).matches() ? now : UUID.randomUUID().toString();
    }
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String handed = request.getHeader(TRACE_HEADER);
        String requestId = handed != null && TRACE.matcher(handed).matches() ? handed : UUID.randomUUID().toString();
        String previousRequestId = MDC.get("requestId");
        MDC.put("requestId", requestId);
        response.setHeader("X-Request-Id", requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            // Keep identifiers, bodies, auth headers, query strings and raw paths out of logs.
            LOG.info("credit_request method={} status={} requestId={}", request.getMethod(), response.getStatus(), requestId);
            if (previousRequestId == null) MDC.remove("requestId"); else MDC.put("requestId", previousRequestId);
        }
    }
}
