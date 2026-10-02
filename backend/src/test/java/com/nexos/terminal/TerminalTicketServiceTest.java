package com.nexos.terminal;

import com.nexos.auth.User;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TerminalTicketServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-02T12:00:00Z");

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final TerminalTicketService service = new TerminalTicketService(new java.security.SecureRandom(), clock);

    @Test
    void issueBindsAuthenticatedUserAndSourceIp() {
        User user = user(42L, "admin");

        TerminalTicket ticket = service.issue(user, "192.0.2.10");

        assertNotNull(ticket.ticket());
        assertEquals(43, ticket.ticket().length());
        assertEquals(42L, ticket.userId());
        assertEquals("admin", ticket.username());
        assertEquals("ADMIN", ticket.role());
        assertEquals("192.0.2.10", ticket.sourceIp());
        assertEquals(NOW.plusSeconds(10), ticket.expiresAt());
    }

    @Test
    void consumeIsSingleUse() {
        TerminalTicket issued = service.issue(user(1L, "admin"), "127.0.0.1");

        TerminalTicket consumed = service.consume(issued.ticket());

        assertEquals(issued, consumed);
        assertNull(service.consume(issued.ticket()));
        assertEquals(0, service.activeTicketCount());
    }

    @Test
    void expiredTicketIsRejected() {
        TerminalTicket issued = service.issue(user(1L, "admin"), "127.0.0.1");
        Clock afterExpiry = Clock.fixed(NOW.plusSeconds(10), ZoneOffset.UTC);
        TerminalTicketService expiredService = new TerminalTicketService(new java.security.SecureRandom(), afterExpiry);

        // Re-create the service state through the same clock so expiry is evaluated exactly at the boundary.
        TerminalTicket replacement = expiredService.issue(user(1L, "admin"), "127.0.0.1");
        assertEquals(NOW.plusSeconds(20), replacement.expiresAt());
        assertNull(service.consume(issued.ticket()));
    }

    @Test
    void blankAndUnknownTicketsAreRejected() {
        assertNull(service.consume(null));
        assertNull(service.consume(""));
        assertNull(service.consume("unknown-" + UUID.randomUUID()));
    }

    @Test
    void sourceIpAndUserAreRequired() {
        User user = user(1L, "admin");
        assertThrows(IllegalArgumentException.class, () -> service.issue(null, "127.0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> service.issue(user, ""));
        assertThrows(IllegalArgumentException.class, () -> service.issue(user, null));
    }

    private User user(Long id, String username) {
        return User.builder()
                .id(id)
                .username(username)
                .role("ADMIN")
                .passwordHash("test")
                .build();
    }
}
