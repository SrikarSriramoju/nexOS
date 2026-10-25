package com.nexos.terminal;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.socket.WebSocketHandler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TerminalTicketHandshakeInterceptorTest {

    @Test
    void ticketIsConsumedBeforeUpgradeAndReplayIsRejected() {
        TerminalTicketService tickets = new TerminalTicketService();
        String value = tickets.issue(
                com.nexos.auth.User.builder().id(1L).username("admin").role("ADMIN").build(),
                null,
                "127.0.0.1");
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        WebSocketHandler handler = mock(WebSocketHandler.class);
        ServerHttpResponse response1 = mock(ServerHttpResponse.class);
        ServerHttpResponse response2 = mock(ServerHttpResponse.class);

        MockHttpServletRequest request = request(value, "127.0.0.1");
        Map<String, Object> attributes = new HashMap<>();
        assertTrue(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request),
                response1,
                handler,
                attributes));
        assertNotNull(attributes.get(TerminalWebSocketHandler.TICKET_ATTRIBUTE));
        verify(response1, never()).setStatusCode(any());

        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request),
                response2,
                handler,
                new HashMap<>()));
        verify(response2).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void ticketSourceMustMatchTheHandshakeSourceAndCannotBeReused() {
        TerminalTicketService tickets = new TerminalTicketService();
        String value = tickets.issue(
                com.nexos.auth.User.builder().id(1L).username("admin").role("ADMIN").build(),
                null,
                "127.0.0.1");
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpResponse responseWrongIp = mock(ServerHttpResponse.class);
        ServerHttpResponse responseOriginalIp = mock(ServerHttpResponse.class);

        // Attempt from wrong IP
        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request(value, "192.0.2.10")),
                responseWrongIp,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(responseWrongIp).setStatusCode(HttpStatus.FORBIDDEN);

        // Ticket must have been consumed; cannot be reused even from original IP
        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request(value, "127.0.0.1")),
                responseOriginalIp,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(responseOriginalIp).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void missingTicketIsRejectedWithForbidden() {
        TerminalTicketService tickets = new TerminalTicketService();
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpResponse response = mock(ServerHttpResponse.class);

        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request(null, "127.0.0.1")),
                response,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void blankTicketIsRejectedWithForbidden() {
        TerminalTicketService tickets = new TerminalTicketService();
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpResponse response = mock(ServerHttpResponse.class);

        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request("   ", "127.0.0.1")),
                response,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void oversizedTicketIsRejectedWithForbidden() {
        TerminalTicketService tickets = new TerminalTicketService();
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpResponse response = mock(ServerHttpResponse.class);

        String oversized = "a".repeat(257);
        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request(oversized, "127.0.0.1")),
                response,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void expiredTicketIsRejectedWithForbidden() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-15T12:00:00Z"));
        TerminalTicketService tickets = new TerminalTicketService(clock);
        String value = tickets.issue(
                com.nexos.auth.User.builder().id(1L).username("admin").role("ADMIN").build(),
                null,
                "127.0.0.1");
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpResponse response = mock(ServerHttpResponse.class);

        // Advance past TTL (10s)
        clock.advance(Duration.ofSeconds(11));

        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request(value, "127.0.0.1")),
                response,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void nonAdminRoleTicketIsRejectedWithForbidden() {
        TerminalTicketService tickets = new TerminalTicketService();
        String value = tickets.issue(
                com.nexos.auth.User.builder().id(2L).username("operator").role("OPERATOR").build(),
                null,
                "127.0.0.1");
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpResponse response = mock(ServerHttpResponse.class);

        assertFalse(interceptor.beforeHandshake(
                new ServletServerHttpRequest(request(value, "127.0.0.1")),
                response,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void nonServletRequestIsRejectedWithForbidden() {
        TerminalTicketService tickets = new TerminalTicketService();
        TerminalTicketHandshakeInterceptor interceptor = new TerminalTicketHandshakeInterceptor(tickets);
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        ServerHttpResponse response = mock(ServerHttpResponse.class);

        assertFalse(interceptor.beforeHandshake(
                request,
                response,
                mock(WebSocketHandler.class),
                new HashMap<>()));
        verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    }

    private static MockHttpServletRequest request(String ticket, String sourceIp) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws/terminal");
        if (ticket != null) {
            request.setParameter("ticket", ticket);
        }
        request.setRemoteAddr(sourceIp);
        return request;
    }

    private static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration d) {
            this.now = this.now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
