package com.nexos.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Login rate limiter per security architecture doc 7 §5:
 * "rate limit + exponential lockout on /api/auth/login, generic error
 * messages (don't reveal whether the username exists)".
 *
 * <p>Counts failed attempts by client IP. On a successful login the count
 * is cleared. Once the threshold is hit, requests from that IP are blocked
 * for a configurable duration. This is in-memory and per-instance — fine
 * for a single-node home server, would need a shared store (Redis) if
 * scaled out.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final int maxAttempts;
    private final long lockoutMillis;
    private final Map<String, AtomicReference<RateState>> stateByIp = new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${nexos.rate-limit.login.max-attempts:5}") int maxAttempts,
            @Value("${nexos.rate-limit.login.lockout-duration-minutes:15}") long lockoutMinutes
    ) {
        this.maxAttempts = maxAttempts;
        this.lockoutMillis = lockoutMinutes * 60 * 1000L;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        if (!"POST".equals(request.getMethod()) || !request.getRequestURI().equals("/api/auth/login")) {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = clientIp(request);
        AtomicReference<RateState> stateRef = stateByIp.computeIfAbsent(ip, k -> new AtomicReference<>(new RateState(0, null)));

        synchronized (stateRef) {
            RateState current = stateRef.get();
            if (current.lockedUntil() != null && current.lockedUntil().isAfter(Instant.now())) {
                long secondsLeft = (current.lockedUntil().getEpochSecond() - Instant.now().getEpochSecond());
                response.setStatus(429);
                response.setHeader("Retry-After", String.valueOf(secondsLeft));
                response.setContentType("application/json");
                response.getWriter().write(
                        "{\"error\":\"Too many login attempts. Try again in " + secondsLeft + " seconds.\"}"
                );
                return;
            }

            // capture state for post-filter
            request.setAttribute("rateLimit.stateRef", stateRef);
            request.setAttribute("rateLimit.ip", ip);
        }

        filterChain.doFilter(request, response);

        // After Spring's auth handling: if the response status is 401,
        // increment. If 200, clear.
        int status = response.getStatus();
        AtomicReference<RateState> ref = (AtomicReference<RateState>) request.getAttribute("rateLimit.stateRef");
        if (ref == null) return;
        synchronized (ref) {
            RateState current = ref.get();
            if (status == 401) {
                int newCount = current.failedCount() + 1;
                if (newCount >= maxAttempts) {
                    ref.set(new RateState(newCount, Instant.now().plusMillis(lockoutMillis)));
                } else {
                    ref.set(new RateState(newCount, current.lockedUntil()));
                }
            } else if (status == 200) {
                ref.set(new RateState(0, null));
            }
        }
    }

    private String clientIp(HttpServletRequest request) {
        String fwd = request.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            return fwd.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    public void resetForTest() {
        stateByIp.clear();
    }

    record RateState(int failedCount, Instant lockedUntil) {}
}
