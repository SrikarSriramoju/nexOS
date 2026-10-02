package com.nexos.terminal;

import java.time.Instant;

public record TerminalTicket(
        String ticket,
        Long userId,
        String username,
        String role,
        String sourceIp,
        Instant expiresAt
) {
}
