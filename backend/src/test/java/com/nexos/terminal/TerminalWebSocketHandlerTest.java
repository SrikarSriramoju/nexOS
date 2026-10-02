package com.nexos.terminal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TerminalWebSocketHandlerTest {
    @Test
    void validAdminTicketIsConsumedAndReplacedWithAuthoritativeIdentity() throws Exception {
        TerminalTicketService tickets = mock(TerminalTicketService.class);
        TerminalAgentClient agentClient = mock(TerminalAgentClient.class);
        TerminalAgentClient.TerminalConnection connection = mock(TerminalAgentClient.TerminalConnection.class);
        TerminalTicket ticket = ticket("ticket-1", "127.0.0.1", "ADMIN");
        when(tickets.consume("ticket-1")).thenReturn(ticket);
        when(agentClient.open(ticket, TerminalWebSocketHandler.DEFAULT_COLS, TerminalWebSocketHandler.DEFAULT_ROWS))
                .thenReturn(connection);

        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(tickets, agentClient, new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, "ticket-1");
        WebSocketSession session = session(attributes, "127.0.0.1");
        when(session.isOpen()).thenReturn(false);

        handler.afterConnectionEstablished(session);

        verify(tickets).consume("ticket-1");
        verify(agentClient).open(ticket, TerminalWebSocketHandler.DEFAULT_COLS, TerminalWebSocketHandler.DEFAULT_ROWS);
        assertSame(ticket, attributes.get(TerminalWebSocketHandler.TICKET_ATTRIBUTE));
        assertSame(connection, attributes.get(TerminalWebSocketHandler.class.getName() + ".agent"));
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void missingTicketIsRejectedWithoutConsumingAnything() throws Exception {
        TerminalTicketService tickets = mock(TerminalTicketService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(tickets, mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.afterConnectionEstablished(session);

        verifyNoInteractions(tickets);
        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void invalidTicketIsRejected() throws Exception {
        TerminalTicketService tickets = mock(TerminalTicketService.class);
        when(tickets.consume("bad")).thenReturn(null);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(tickets, mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, "bad");
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.afterConnectionEstablished(session);

        verify(tickets).consume("bad");
        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void nonAdminTicketIsRejected() throws Exception {
        TerminalTicketService tickets = mock(TerminalTicketService.class);
        TerminalTicket ticket = ticket("viewer", "127.0.0.1", "VIEWER");
        when(tickets.consume("viewer")).thenReturn(ticket);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(tickets, mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, "viewer");
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.afterConnectionEstablished(session);

        verify(tickets).consume("viewer");
        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void sourceIpMismatchIsRejected() throws Exception {
        TerminalTicketService tickets = mock(TerminalTicketService.class);
        TerminalTicket ticket = ticket("ip-bound", "192.0.2.10", "ADMIN");
        when(tickets.consume("ip-bound")).thenReturn(ticket);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(tickets, mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, "ip-bound");
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.afterConnectionEstablished(session);

        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void textMessagesAreNotAcceptedAsTerminalProtocol() throws Exception {
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.handleMessage(session, new TextMessage("id"));

        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    private static TerminalTicket ticket(String value, String sourceIp, String role) {
        return new TerminalTicket(value, 42L, "admin", role, sourceIp, Instant.now().plusSeconds(10));
    }

    private static WebSocketSession session(Map<String, Object> attributes, String remoteIp) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getAttributes()).thenReturn(attributes);
        when(session.getRemoteAddress()).thenReturn(new InetSocketAddress(remoteIp, 12345));
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
