package com.nexos.terminal;

import com.nexos.auth.User;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TerminalTicketControllerTest {
    @Test
    void issueTicketReturnsShortLivedTicketForAuthenticatedUser() {
        TerminalTicketService service = mock(TerminalTicketService.class);
        TerminalTicketController controller = new TerminalTicketController(service);
        Authentication authentication = mock(Authentication.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        User user = User.builder()
                .id(7L)
                .username("admin")
                .role("ADMIN")
                .passwordHash("test")
                .build();
        TerminalTicket ticket = new TerminalTicket(
                "ticket-value",
                7L,
                "admin",
                "ADMIN",
                "198.51.100.10",
                Instant.parse("2026-10-02T12:00:10Z")
        );

        when(authentication.getPrincipal()).thenReturn(user);
        when(request.getRemoteAddr()).thenReturn("198.51.100.10");
        when(service.issue(user, "198.51.100.10")).thenReturn(ticket);

        var response = controller.issueTicket(authentication, request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(new TerminalTicketController.TicketResponse(
                "ticket-value", Instant.parse("2026-10-02T12:00:10Z")), response.getBody());
    }

    @Test
    void controllerRequiresAdminRole() throws Exception {
        var method = TerminalTicketController.class.getDeclaredMethod(
                "issueTicket", Authentication.class, HttpServletRequest.class);
        var annotation = method.getAnnotation(PreAuthorize.class);

        assertNotNull(annotation);
        assertEquals("hasRole('ADMIN')", annotation.value());
    }

    @Test
    void nonUserPrincipalIsRejected() {
        TerminalTicketService service = mock(TerminalTicketService.class);
        TerminalTicketController controller = new TerminalTicketController(service);
        Authentication authentication = mock(Authentication.class);
        HttpServletRequest request = mock(HttpServletRequest.class);

        when(authentication.getPrincipal()).thenReturn("unexpected-principal");

        var response = controller.issueTicket(authentication, request);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }
}
