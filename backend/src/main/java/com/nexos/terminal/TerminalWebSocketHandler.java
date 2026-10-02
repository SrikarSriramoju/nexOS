package com.nexos.terminal;

import lombok.RequiredArgsConstructor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.InetSocketAddress;

/**
 * Authenticates a terminal WebSocket using a single-use backend-issued ticket.
 *
 * The ticket is the only source of terminal identity at this boundary. Browser
 * supplied user, role, and source-IP values are deliberately ignored.
 *
 * PTY/agent attachment is intentionally not performed here yet; a later stage
 * owns the persistent connection to nexos-agent.
 */
@RequiredArgsConstructor
public class TerminalWebSocketHandler extends TextWebSocketHandler {
    static final String TICKET_ATTRIBUTE = TerminalWebSocketHandler.class.getName() + ".ticket";

    private static final CloseStatus AUTHENTICATION_FAILED = CloseStatus.POLICY_VIOLATION;

    private final TerminalTicketService ticketService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Object rawTicket = session.getAttributes().get(TICKET_ATTRIBUTE);
        if (!(rawTicket instanceof String ticket) || ticket.isBlank()) {
            closeUnauthorized(session);
            return;
        }

        TerminalTicket terminalTicket = ticketService.consume(ticket);
        if (terminalTicket == null || !isAllowedRole(terminalTicket) || !matchesSourceIp(session, terminalTicket)) {
            closeUnauthorized(session);
            return;
        }

        // Replace the one-time credential with the server-authoritative identity.
        // No browser-provided identity is retained or trusted.
        session.getAttributes().put(TICKET_ATTRIBUTE, terminalTicket);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        // Terminal data/control framing is implemented by the persistent agent
        // bridge. Text messages are not a terminal protocol message at this layer.
        if (!(session.getAttributes().get(TICKET_ATTRIBUTE) instanceof TerminalTicket)) {
            closeUnauthorized(session);
        }
    }

    private static boolean isAllowedRole(TerminalTicket ticket) {
        return "ADMIN".equals(ticket.role());
    }

    private static boolean matchesSourceIp(WebSocketSession session, TerminalTicket ticket) {
        InetSocketAddress remote = session.getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            return false;
        }
        return ticket.sourceIp().equals(remote.getAddress().getHostAddress());
    }

    private static void closeUnauthorized(WebSocketSession session) throws Exception {
        if (session.isOpen()) {
            session.close(AUTHENTICATION_FAILED);
        }
    }
}
