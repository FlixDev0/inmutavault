package flixstack.inmutavault.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Limits how many backup/restore requests can be made per time window,
 * regardless of whether the API key is valid. This protects against both
 * brute-force key guessing attempts and accidental/malicious request floods
 * that could overwhelm MySQL, MinIO, or the host's CPU with concurrent
 * backup operations.
 *
 * Uses a single shared bucket (not per-IP) since this system has exactly
 * one legitimate caller (the operator/scheduler) — a global limit is simpler
 * and sufficient for this threat model, unlike a multi-tenant public API
 * where per-client limits would be necessary.
 */
@Component
@Order(1) // Run before the API key filter, so floods are rejected early
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    /**
     * Allows up to 5 requests per minute, refilling gradually.
     * Generous enough for legitimate manual testing/operations, but tight
     * enough to make brute-force key guessing impractically slow.
    */
    private final Bucket bucket = Bucket.builder()
            .addLimit(Bandwidth.classic(5, io.github.bucket4j.Refill.greedy(5, Duration.ofMinutes(1))))
            .build();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        if (!request.getRequestURI().startsWith("/backup")) {
            filterChain.doFilter(request, response);
            return;
        }

        if (bucket.tryConsume(1)) {
            filterChain.doFilter(request, response);
        } else {
            log.warn("Rate limit exceeded for request to {}", request.getRequestURI());
            response.setStatus(429); // 429 Too Many Requests
            response.getWriter().write("Rate limit exceeded. Try again later.");
        }
    }
}
