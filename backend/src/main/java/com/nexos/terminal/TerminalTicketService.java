package com.nexos.terminal;

import com.nexos.auth.User;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TerminalTicketService {
    private static final Duration TICKET_TTL = Duration.ofSeconds(10);
    private static final int MAX_ACTIVE_TICKETS = 256;
    private static final int TOKEN_BYTES = 32;

    private final SecureRandom secureRandom;
    private final Clock clock;
    private final Map<String, TerminalTicket> tickets = new ConcurrentHashMap<>();

    public TerminalTicketService() {
        this(new SecureRandom(), Clock.systemUTC());
    }

    TerminalTicketService(SecureRandom secureRandom, Clock clock) {
        this.secureRandom = secureRandom;
        this.clock = clock;
    }

    public TerminalTicket issue(User user, String sourceIp) {
        if (user == null) {
            throw new IllegalArgumentException("Authenticated user is required");
        }
        if (sourceIp == null || sourceIp.isBlank()) {
            throw new IllegalArgumentException("Source IP is required");
        }

        purgeExpired();
        if (tickets.size() >= MAX_ACTIVE_TICKETS) {
            throw new IllegalStateException("terminal ticket capacity reached");
        }

        String ticket;
        do {
            byte[] bytes = new byte[TOKEN_BYTES];
            secureRandom.nextBytes(bytes);
            ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } while (tickets.containsKey(ticket));

        Instant expiresAt = clock.instant().plus(TICKET_TTL);
        TerminalTicket result = new TerminalTicket(
                ticket,
                user.getId(),
                user.getUsername(),
                user.getRole(),
                sourceIp,
                expiresAt
        );
        tickets.put(ticket, result);
        return result;
    }

    public TerminalTicket consume(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return null;
        }

        TerminalTicket result = tickets.remove(ticket);
        if (result == null) {
            return null;
        }
        if (!result.expiresAt().isAfter(clock.instant())) {
            return null;
        }
        return result;
    }

    int activeTicketCount() {
        purgeExpired();
        return tickets.size();
    }

    private void purgeExpired() {
        Instant now = clock.instant();
        tickets.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
    }
}
