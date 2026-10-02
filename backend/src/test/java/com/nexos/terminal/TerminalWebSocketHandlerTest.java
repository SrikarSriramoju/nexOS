package com.nexos.terminal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TerminalWebSocketHandlerTest {
    private static final String AGENT_ATTRIBUTE = TerminalWebSocketHandler.class.getName() + ".agent";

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
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void agentOpenFailureClosesWebSocketWithServerError() throws Exception {
        TerminalTicketService tickets = mock(TerminalTicketService.class);
        TerminalAgentClient agentClient = mock(TerminalAgentClient.class);
        TerminalTicket ticket = ticket("agent-failure", "127.0.0.1", "ADMIN");
        when(tickets.consume("agent-failure")).thenReturn(ticket);
        when(agentClient.open(ticket, TerminalWebSocketHandler.DEFAULT_COLS, TerminalWebSocketHandler.DEFAULT_ROWS))
                .thenThrow(new IOException("agent unavailable"));

        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(tickets, agentClient, new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, "agent-failure");
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.afterConnectionEstablished(session);

        verify(session).close(CloseStatus.SERVER_ERROR);
    }

    @Test
    void binaryMessagesAreForwardedAsTerminalInputFrames() throws Exception {
        TerminalAgentClient.TerminalConnection connection = mock(TerminalAgentClient.TerminalConnection.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(AGENT_ATTRIBUTE, connection);
        WebSocketSession session = session(attributes, "127.0.0.1");
        byte[] input = "ls -la\n".getBytes(StandardCharsets.UTF_8);

        handler.handleMessage(session, new BinaryMessage(input));

        verify(connection).writeFrame(TerminalAgentClient.FRAME_INPUT, input);
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void resizeMessagesAreForwardedAsValidatedResizeFrames() throws Exception {
        TerminalAgentClient.TerminalConnection connection = mock(TerminalAgentClient.TerminalConnection.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(AGENT_ATTRIBUTE, connection);
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.handleMessage(session, new TextMessage("{\"type\":\"resize\",\"cols\":120,\"rows\":40}"));

        var captor = org.mockito.ArgumentCaptor.forClass(byte[].class);
        verify(connection).writeFrame(eq(TerminalAgentClient.FRAME_RESIZE), captor.capture());
        JsonNode payload = new ObjectMapper().readTree(captor.getValue());
        assertEquals("v1", payload.path("version").asText());
        assertEquals("resize", payload.path("type").asText());
        assertEquals(120, payload.path("cols").asInt());
        assertEquals(40, payload.path("rows").asInt());
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void malformedControlMessageIsRejectedWithBadData() throws Exception {
        TerminalAgentClient.TerminalConnection connection = mock(TerminalAgentClient.TerminalConnection.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(AGENT_ATTRIBUTE, connection);
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.handleMessage(session, new TextMessage("not-json"));

        verify(session).close(CloseStatus.BAD_DATA);
        verifyNoInteractions(connection);
    }

    @Test
    void outputFramesAreForwardedAsBinaryWebSocketMessages() throws Exception {
        TerminalAgentClient.TerminalConnection connection = mock(TerminalAgentClient.TerminalConnection.class);
        CountDownLatch sent = new CountDownLatch(1);
        WebSocketSession session = session(new HashMap<>(), "127.0.0.1");
        when(session.isOpen()).thenReturn(true, false);
        doAnswer(invocation -> {
            sent.countDown();
            return null;
        }).when(session).sendMessage(any(WebSocketMessage.class));
        byte[] output = "nexos-shell$ ".getBytes(StandardCharsets.UTF_8);
        when(connection.readFrame()).thenReturn(new TerminalAgentClient.Frame(
                TerminalAgentClient.FRAME_OUTPUT, output));

        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        session.getAttributes().put(AGENT_ATTRIBUTE, connection);

        invokeOutputPump(handler, session, connection);

        assertTrue(sent.await(2, TimeUnit.SECONDS));
        var captor = org.mockito.ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(session, timeout(2000)).sendMessage(captor.capture());
        assertInstanceOf(BinaryMessage.class, captor.getValue());
        BinaryMessage message = (BinaryMessage) captor.getValue();
        byte[] received = new byte[message.getPayloadLength()];
        message.getPayload().get(received);
        assertArrayEquals(output, received);
    }

    @Test
    void closeFrameClosesWebSocketNormally() throws Exception {
        TerminalAgentClient.TerminalConnection connection = mock(TerminalAgentClient.TerminalConnection.class);
        CountDownLatch closed = new CountDownLatch(1);
        WebSocketSession session = session(new HashMap<>(), "127.0.0.1");
        when(session.isOpen()).thenReturn(true);
        doAnswer(invocation -> {
            closed.countDown();
            return null;
        }).when(session).close(CloseStatus.NORMAL);
        when(connection.readFrame()).thenReturn(new TerminalAgentClient.Frame(
                TerminalAgentClient.FRAME_CLOSE, new byte[0]));

        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        session.getAttributes().put(AGENT_ATTRIBUTE, connection);

        invokeOutputPump(handler, session, connection);

        assertTrue(closed.await(2, TimeUnit.SECONDS));
        verify(session, timeout(2000)).close(CloseStatus.NORMAL);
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
    void textMessagesAreNotAcceptedWithoutAgentConnection() throws Exception {
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(
                mock(TerminalTicketService.class), mock(TerminalAgentClient.class), new ObjectMapper());
        Map<String, Object> attributes = new HashMap<>();
        WebSocketSession session = session(attributes, "127.0.0.1");

        handler.handleMessage(session, new TextMessage("id"));

        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    private static void invokeOutputPump(
            TerminalWebSocketHandler handler,
            WebSocketSession session,
            TerminalAgentClient.TerminalConnection connection) throws Exception {
        var method = TerminalWebSocketHandler.class.getDeclaredMethod(
                "startOutputPump", WebSocketSession.class, TerminalAgentClient.TerminalConnection.class);
        method.setAccessible(true);
        method.invoke(handler, session, connection);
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
