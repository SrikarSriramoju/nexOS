package com.nexos.terminal;

import com.nexos.auth.User;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TerminalTicketServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-13T16:30:00Z");

    @Test
    void ticketsAreSingleUseAndCarryResumeSession() {
        TerminalTicketService service = new TerminalTicketService(Clock.fixed(NOW, ZoneOffset.UTC));
        User user = User.builder().id(7L).username("admin").role("ADMIN").build();

        String value = service.issue(user, "session-123", "127.0.0.1");
        TerminalTicketService.Ticket ticket = service.consume(value);

        assertNotNull(ticket);
        assertEquals(7L, ticket.userId());
        assertEquals("admin", ticket.username());
        assertEquals("session-123", ticket.resumeSessionId());
        assertEquals("127.0.0.1", ticket.sourceIp());
        assertNull(service.consume(value));
    }

    @Test
    void expiredTicketsAreRejectedAndRemoved() {
        MutableClock clock = new MutableClock(NOW);
        TerminalTicketService service = new TerminalTicketService(clock);
        User user = User.builder().id(7L).username("admin").role("ADMIN").build();

        String value = service.issue(user, null, "127.0.0.1");
        clock.advanceSeconds(11);

        assertNull(service.consume(value));
        assertNull(service.consume(value));
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant current) {
            this.current = current;
        }

        private void advanceSeconds(long seconds) {
            current = current.plusSeconds(seconds);
        }

        @Override
        public ZoneOffset getZone() { return ZoneOffset.UTC; }

        @Override
        public Clock withZone(java.time.ZoneId zone) { return this; }

        @Override
        public Instant instant() { return current; }
    }


    @Test
    void concurrentIssuanceNeverExceedsTicketCapacity() throws Exception {
        TerminalTicketService service =
                new TerminalTicketService(Clock.fixed(NOW, ZoneOffset.UTC));
        User user = User.builder()
                .id(7L)
                .username("admin")
                .role("ADMIN")
                .build();

        int attempts = 300;
        int workers = 32;
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successful = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < attempts; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();

                    try {
                        service.issue(user, null, "127.0.0.1");
                        successful.incrementAndGet();
                    } catch (IllegalStateException expected) {
                        rejected.incrementAndGet();
                    }
                    return null;
                }));
            }

            ready.await();
            start.countDown();

            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(256, successful.get(),
                "ticket issuance must stop at the configured capacity");
        assertEquals(attempts - 256, rejected.get(),
                "all excess ticket requests must be rejected");
    }

}
