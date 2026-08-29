package com.nexos;

import com.nexos.security.RateLimitFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for login rate limiting.
 *
 * Per security architecture doc 7 §5: "rate limit + exponential lockout
 * on /api/auth/login, generic error messages (don't reveal whether the
 * username exists)."
 *
 * The rate limit filter is tested at the unit level (no full Spring context
 * needed) because Spring Boot 4 removed AutoConfigureMockMvc — the new
 * pattern is to test filters directly against MockHttpServletRequest /
 * MockHttpServletResponse.
 */
class RateLimitTest {

    private RateLimitFilter filter;

    @BeforeEach
    void setup() {
        filter = new RateLimitFilter(5, 15);
    }

    @Test
    @DisplayName("does not block requests that are not login")
    void doesNotBlockNonLogin() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/system/info");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, resp, chain);

        assertEquals(200, resp.getStatus());
    }

    @Test
    @DisplayName("blocks 6th request from same IP after 5 failed logins")
    void blocksAfterMaxAttempts() throws Exception {
        // Simulate 5 failed logins (the filter just observes response status)
        for (int i = 0; i < 5; i++) {
            simulateLoginAttempt(null, 401);
        }

        // 6th request should be rate-limited
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr("192.0.2.1");
        req.setContentType("application/json");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, resp, chain);

        assertEquals(429, resp.getStatus());
        assertNotNull(resp.getHeader("Retry-After"));
        assertTrue(resp.getContentAsString().contains("Too many login attempts"),
                "Expected 429 body to mention rate limit");
    }

    @Test
    @DisplayName("a successful login resets the failure counter")
    void successfulLoginResetsCounter() throws Exception {
        // 3 failed attempts
        for (int i = 0; i < 3; i++) {
            simulateLoginAttempt("192.0.2.10", 401);
        }

        // 1 successful login (200)
        simulateLoginAttempt("192.0.2.10", 200);

        // We should now be able to attempt 5 more failures without getting blocked
        for (int i = 0; i < 4; i++) {
            simulateLoginAttempt("192.0.2.10", 401);
        }

        // 5th total since the success should still be allowed
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr("192.0.2.10");
        req.setContentType("application/json");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, resp, chain);

        // 5 failures since last reset: not yet 6 → not blocked
        // The filter only blocks before passing through, then the chain runs
        // and returns whatever it would. Since we passed 200, the filter
        // would reset to 0. So the 5th call after 4 failures should NOT be blocked.
        // Actually our test: 4 failures since last reset, this is the 5th.
        // 5 failures = max, but blocking is on the 6th. So this should pass through.
        assertEquals(200, resp.getStatus(), "5th failure should still pass through, not be blocked");
    }

    @Test
    @DisplayName("different IPs are tracked independently")
    void differentIpsTrackedSeparately() throws Exception {
        // IP1: 5 failures
        for (int i = 0; i < 5; i++) {
            simulateLoginAttempt("10.0.0.1", 401);
        }

        // IP2: should not be blocked
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr("10.0.0.2");
        req.setContentType("application/json");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, resp, chain);

        assertEquals(200, resp.getStatus(), "Different IP should not be blocked by another IP's failures");
    }

    private void simulateLoginAttempt(String ip, int finalStatus) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
        if (ip != null) {
            req.setRemoteAddr(ip);
        } else {
            req.setRemoteAddr("192.0.2.1");
        }
        req.setContentType("application/json");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        // Use a real chain that lets us set the response status
        FilterChain chain = (ServletRequest r, ServletResponse s) -> {
            ((HttpServletResponse) s).setStatus(finalStatus);
        };

        filter.doFilter(req, resp, chain);
    }
}
