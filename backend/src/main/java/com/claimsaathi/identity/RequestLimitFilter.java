package com.claimsaathi.identity;

import com.claimsaathi.shared.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Limits sign-in attempts and all API requests per address, and the size of JSON bodies. Counts are per server instance. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestLimitFilter extends OncePerRequestFilter {
    private static final long MAX_JSON_BYTES = 1_000_000;
    private final Map<String, Integer> requests = new ConcurrentHashMap<>();
    private final Map<String, Integer> signIns = new ConcurrentHashMap<>();
    private final int limit;
    private final int signInLimit;

    RequestLimitFilter(AppProperties properties) {
        this.limit = properties.requestsPerMinute();
        this.signInLimit = properties.authRequestsPerMinute();
    }

    @Scheduled(fixedRate = 60_000)
    void startNewWindow() {
        requests.clear();
        signIns.clear();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean post = "POST".equals(request.getMethod());
        boolean signIn = post && (path.startsWith("/api/auth/") || path.equals("/api/demo"));
        if (path.startsWith("/api/") && requests.merge(request.getRemoteAddr(), 1, Integer::sum) > limit
                || signIn && signIns.merge(request.getRemoteAddr(), 1, Integer::sum) > signInLimit) {
            response.setHeader("Retry-After", "60");
            response.sendError(429);
            return;
        }
        String type = request.getContentType();
        boolean multipart = type != null && type.toLowerCase().startsWith("multipart/");
        boolean unknownLength = request.getContentLengthLong() < 0 && request.getHeader("Transfer-Encoding") != null;
        if (!multipart && (unknownLength || request.getContentLengthLong() > MAX_JSON_BYTES)) {
            response.sendError(413);
            return;
        }
        chain.doFilter(request, response);
    }
}
