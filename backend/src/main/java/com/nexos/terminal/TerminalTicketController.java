package com.nexos.terminal;

import com.nexos.auth.User;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/terminal")
@RequiredArgsConstructor
public class TerminalTicketController {
    private final TerminalTicketService ticketService;

    @PostMapping("/ticket")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> issueTicket(Authentication authentication, HttpServletRequest request) {
        if (!(authentication.getPrincipal() instanceof User user)) {
            return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        }

        try {
            TerminalTicket ticket = ticketService.issue(user, request.getRemoteAddr());
            return ResponseEntity.ok(new TicketResponse(ticket.ticket(), ticket.expiresAt()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(429).body(Map.of("error", "terminal ticket capacity reached"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "invalid terminal ticket request"));
        }
    }

    public record TicketResponse(String ticket, Instant expiresAt) {}
}
