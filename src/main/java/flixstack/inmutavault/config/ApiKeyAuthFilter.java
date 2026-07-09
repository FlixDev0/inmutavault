package flixstack.inmutavault.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
/**
 * Authenticates requests using a static API Key sent via the "X-API-Key"
 * header, instead of username/password. Appropriate for machine-to-machine
 * or administrative endpoints where there is no human user session —
 * only a single trusted caller (e.g. an operator's terminal or a script).
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthFilter.class);
    private static final String API_KEY_HEADER = "X-API-Key";
    private boolean isTimingSafeEqual(String provided, String expected) {
        byte[] providedBytes = provided.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] expectedBytes = expected.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return java.security.MessageDigest.isEqual(providedBytes, expectedBytes);
    }

    @Value("${backup.api-key}")
    private String expectedApiKey;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String providedKey = request.getHeader(API_KEY_HEADER);

        if (providedKey != null && isTimingSafeEqual(providedKey, expectedApiKey)) {
            var authentication = new UsernamePasswordAuthenticationToken("backup-operator", null,
                    Collections.emptyList());
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } else {
            log.warn("Rejected request to {} missing or invalid API key", request.getRequestURI());
        }
        filterChain.doFilter(request, response);
    }
}