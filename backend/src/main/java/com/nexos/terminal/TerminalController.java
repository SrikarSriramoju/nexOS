package com.nexos.terminal;

import com.nexos.auth.User;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Map;

@RestController
@RequestMapping("/api/terminal")
@RequiredArgsConstructor
public class TerminalController {
    private final TerminalTicketService tickets;

    @PostMapping("/ticket")
    public ResponseEntity<?> ticket(Authentication authentication,
                                    HttpServletRequest httpRequest,
                                    @RequestBody(required = false) TicketRequest request) {
        if (authentication == null || !authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
        }
        String resumeSessionId = request == null ? null : request.sessionId();
        if (resumeSessionId != null && (resumeSessionId.isBlank() || resumeSessionId.length() > 128
                || !resumeSessionId.matches("[A-Za-z0-9-]+"))) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid terminal session"));
        }
        try {
            if (!(authentication.getPrincipal() instanceof User user)) {
                return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
            }
            String sourceIp = httpRequest == null ? null : httpRequest.getRemoteAddr();
            if (sourceIp == null || sourceIp.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Terminal source is unavailable"));
            }
            return ResponseEntity.ok(Map.of("ticket", tickets.issue(user, resumeSessionId, sourceIp), "expiresIn", 10));
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(429).body(Map.of("error", "Too many terminal tickets"));
        }
    }

    public record TicketRequest(String sessionId) {}
}
