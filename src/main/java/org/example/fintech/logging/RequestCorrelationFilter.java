package org.example.fintech.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * First filter in the chain. Assigns (or propagates) a request id, puts it in
 * the MDC so every log line of this request carries it, echoes it back in the
 * {@code X-Request-Id} header, and emits one access-log line per request with
 * method, path, status and latency.
 *
 * <p>Clients may supply their own id (e.g. a gateway trace id); it is accepted
 * only if it is a short, safe token, otherwise a fresh UUID is used.</p>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestCorrelationFilter extends OncePerRequestFilter {

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9._-]{8,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String requestId = resolveRequestId(request);
        long started = System.nanoTime();

        MDC.put(MdcKeys.REQUEST_ID, requestId);
        MDC.put(MdcKeys.HTTP_METHOD, request.getMethod());
        MDC.put(MdcKeys.PATH, request.getRequestURI());
        response.setHeader(MdcKeys.REQUEST_ID_HEADER, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            int status = response.getStatus();
            if (!isNoise(request.getRequestURI())) {
                if (status >= 500) {
                    log.error("http {} {} -> {} in {}ms", request.getMethod(), request.getRequestURI(), status, elapsedMs);
                } else if (status >= 400) {
                    log.warn("http {} {} -> {} in {}ms", request.getMethod(), request.getRequestURI(), status, elapsedMs);
                } else {
                    log.info("http {} {} -> {} in {}ms", request.getMethod(), request.getRequestURI(), status, elapsedMs);
                }
            }
            MDC.clear();
        }
    }

    private static String resolveRequestId(HttpServletRequest request) {
        String supplied = request.getHeader(MdcKeys.REQUEST_ID_HEADER);
        return supplied != null && SAFE_ID.matcher(supplied).matches() ? supplied : UUID.randomUUID().toString();
    }

    private static boolean isNoise(String uri) {
        return uri.startsWith("/actuator") || uri.startsWith("/swagger-ui") || uri.startsWith("/v3/api-docs");
    }
}
