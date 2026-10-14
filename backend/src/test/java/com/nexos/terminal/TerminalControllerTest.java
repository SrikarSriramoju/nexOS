package com.nexos.terminal;

import com.nexos.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TerminalControllerTest {
    private final TerminalTicketService tickets = new TerminalTicketService();
    private final TerminalController controller = new TerminalController(tickets);
    private final HttpServletRequest request = org.mockito.Mockito.mock(HttpServletRequest.class);

    @Test
    void unauthenticatedAndNonAdminCallersAreRejected() {
        ResponseEntity<?> unauthenticated = controller.ticket(null, request, new TerminalController.TicketRequest(null));
        assertEquals(403, unauthenticated.getStatusCode().value());

        Authentication operator = authentication("OPERATOR");
        ResponseEntity<?> nonAdmin = controller.ticket(operator, request, new TerminalController.TicketRequest(null));
        assertEquals(403, nonAdmin.getStatusCode().value());
    }

    @Test
    void adminReceivesTicketAndInvalidResumeIdsAreRejected() {
        org.mockito.Mockito.when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        ResponseEntity<?> response = controller.ticket(authentication("ADMIN"), request, new TerminalController.TicketRequest(null));
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody() instanceof Map<?, ?> body && body.get("ticket") instanceof String);

        ResponseEntity<?> invalid = controller.ticket(authentication("ADMIN"), request,
                new TerminalController.TicketRequest("not valid"));
        assertEquals(400, invalid.getStatusCode().value());
    }

    private static Authentication authentication(String role) {
        User user = User.builder().id(1L).username("admin").role(role).build();
        return new UsernamePasswordAuthenticationToken(user, null,
                java.util.List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
