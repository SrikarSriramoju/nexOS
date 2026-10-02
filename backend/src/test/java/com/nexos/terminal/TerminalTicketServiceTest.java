package com.nexos.terminal;

import com.nexos.auth.User;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TerminalTicketServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-02T12:00:00Z");

    @Test
    void issueBindsAuthenticatedUserAndSourceIp() {
        TerminalTicketService service = serviceAt(NOW);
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
        TerminalTicketService service = serviceAt(NOW);
        TerminalTicket issued = service.issue(user(1L, "admin"), "127.0.0.1");

        TerminalTicket consumed = service.consume(issued.ticket());

        assertEquals(issued, consumed);
        assertNull(service.consume(issued.ticket()));
        assertEquals(0, service.activeTicketCount());
    }

    @Test
    void expiredTicketIsRejected() {
        MutableClock clock = new MutableClock(NOW);
        TerminalTicketService service = new TerminalTicketService(new SecureRandom(), clock);
        TerminalTicket issued = service.issue(user(1L, "admin"), "127.0.0.1");

        clock.advance(Duration.ofSeconds(10));

        assertNull(service.consume(issued.ticket()));
        assertEquals(0, service.activeTicketCount());
    }

    @Test
    void blankAndUnknownTicketsAreRejected() {
        TerminalTicketService service = serviceAt(NOW);

        assertNull(service.consume(null));
        assertNull(service.consume(""));
        assertNull(service.consume("unknown-" + UUID.randomUUID()));
    }

    @Test
    void sourceIpAndUserAreRequired() {
        TerminalTicketService service = serviceAt(NOW);
        User user = user(1L, "admin");

        assertThrows(IllegalArgumentException.class, () -> service.issue(null, "127.0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> service.issue(user, ""));
        assertThrows(IllegalArgumentException.class, () -> service.issue(user, null));
    }

    private TerminalTicketService serviceAt(Instant instant) {
        return new TerminalTicketService(new SecureRandom(), Clock.fixed(instant, ZoneOffset.UTC));
    }

    private User user(Long id, String username) {
        return User.builder()
                .id(id)
                .username(username)
                .role("ADMIN")
                .passwordHash("test")
                .build();
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
