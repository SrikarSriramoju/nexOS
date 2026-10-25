package com.nexos.terminal;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * Rejects invalid or replayed terminal tickets before the WebSocket upgrade.
 * The ticket is consumed here, not after a 101 response, so an attacker cannot
 * establish an unauthenticated socket and only then receive a policy close.
 */
@RequiredArgsConstructor
final class TerminalTicketHandshakeInterceptor implements HandshakeInterceptor {
    private final TerminalTicketService tickets;

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler handler,
            Map<String, Object> attributes) {

        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
            response.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN);
            return false;
        }

        HttpServletRequest servlet = servletRequest.getServletRequest();
        String value = servlet.getParameter("ticket");

        if (value == null || value.isBlank() || value.length() > 256) {
            response.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN);
            return false;
        }

        TerminalTicketService.Ticket ticket = tickets.consume(value);
        String sourceIp = servlet.getRemoteAddr();

        if (ticket == null
                || !"ADMIN".equals(ticket.role())
                || sourceIp == null
                || !sourceIp.equals(ticket.sourceIp())) {
            response.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN);
            return false;
        }

        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, ticket);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception exception) {
        // No state is retained after the handshake.
    }
}
