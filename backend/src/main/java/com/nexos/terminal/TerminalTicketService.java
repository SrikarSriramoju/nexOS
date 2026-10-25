package com.nexos.terminal;

import com.nexos.auth.User;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TerminalTicketService {
    private static final long TTL_SECONDS = 10;
    private static final int MAX_ACTIVE_TICKETS = 256;
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final Clock clock;

    public TerminalTicketService() { this(Clock.systemUTC()); }
    TerminalTicketService(Clock clock) { this.clock = clock; }

    public synchronized String issue(User user, String resumeSessionId, String sourceIp) {
        reapExpired();
        if (tickets.size() >= MAX_ACTIVE_TICKETS) {
            throw new IllegalStateException("terminal ticket capacity reached");
        }
        String ticket = UUID.randomUUID().toString();
        tickets.put(ticket, new Ticket(user.getId(), user.getUsername(), user.getRole(), resumeSessionId, sourceIp,
                Instant.now(clock).plusSeconds(TTL_SECONDS)));
        return ticket;
    }

    public String issue(User user) {
        return issue(user, null, "unknown");
    }

    public String issue(User user, String resumeSessionId) {
        return issue(user, resumeSessionId, "unknown");
    }

    public Ticket consume(String value) {
        if (value == null) return null;
        Ticket ticket = tickets.remove(value);
        return ticket != null && ticket.expiresAt().isAfter(Instant.now(clock)) ? ticket : null;
    }

    @Scheduled(fixedDelay = 30_000)
    synchronized void reapExpired() {
        Instant now = Instant.now(clock);
        tickets.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
    }

    public record Ticket(Long userId, String username, String role, String resumeSessionId, String sourceIp,
                         Instant expiresAt) {}
}
