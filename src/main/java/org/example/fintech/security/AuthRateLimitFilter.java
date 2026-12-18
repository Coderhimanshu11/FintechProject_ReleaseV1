package org.example.fintech.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Duration;

/**
 * Redis-backed fixed-window rate limiter for the public auth endpoints
 * (mitigates credential stuffing and registration spam). Fails open if
 * Redis is unavailable.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.rate-limiter.enabled", havingValue = "true")
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private final StringRedisTemplate redisTemplate;
    private final int limit;

    public AuthRateLimitFilter(StringRedisTemplate redisTemplate,
                               @Value("${app.rate-limiter.limit:20}") int limit) {
        this.redisTemplate = redisTemplate;
        this.limit = limit;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String key = "rl:auth:" + request.getRemoteAddr();
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, Duration.ofMinutes(1));
            }
            if (count != null && count > limit) {
                response.setStatus(429);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write("{\"status\":429,\"error\":\"Too Many Requests\","
                        + "\"message\":\"Rate limit exceeded, try again in a minute\"}");
                return;
            }
        } catch (DataAccessException e) {
            log.warn("Rate limiter unavailable, failing open: {}", e.getMessage());
        }
        filterChain.doFilter(request, response);
    }
}
