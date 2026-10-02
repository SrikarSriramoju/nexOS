package com.nexos.terminal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * Authenticates a terminal WebSocket with a single-use ticket and bridges
 * terminal input/output to the privileged nexos-agent PTY socket.
 */
@RequiredArgsConstructor
public class TerminalWebSocketHandler extends AbstractWebSocketHandler {
    static final String TICKET_ATTRIBUTE = TerminalWebSocketHandler.class.getName() + ".ticket";
    static final int DEFAULT_COLS = 80;
    static final int DEFAULT_ROWS = 24;
    static final int MAX_CONTROL_MESSAGE = 4096;

    private static final CloseStatus AUTHENTICATION_FAILED = CloseStatus.POLICY_VIOLATION;
    private static final CloseStatus TERMINAL_FAILURE = CloseStatus.SERVER_ERROR;

    private final TerminalTicketService ticketService;
    private final TerminalAgentClient agentClient;
    private final ObjectMapper objectMapper;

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

        TerminalAgentClient.TerminalConnection agentConnection;
        try {
            agentConnection = agentClient.open(terminalTicket, DEFAULT_COLS, DEFAULT_ROWS);
        } catch (IOException e) {
            closeWithStatus(session, TERMINAL_FAILURE);
            return;
        }

        // Replace the one-time credential with the server-authoritative identity.
        session.getAttributes().put(TICKET_ATTRIBUTE, terminalTicket);
        session.getAttributes().put(TerminalWebSocketHandler.class.getName() + ".agent", agentConnection);

        sendOpenFrame(session, DEFAULT_COLS, DEFAULT_ROWS);
        startOutputPump(session, agentConnection);
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) throws Exception {
        TerminalAgentClient.TerminalConnection agent = agentConnection(session);
        if (agent == null) {
            closeUnauthorized(session);
            return;
        }
        byte[] payload = new byte[message.getPayloadLength()];
        message.getPayload().get(payload);
        try {
            agent.writeFrame(TerminalAgentClient.FRAME_INPUT, payload);
        } catch (IOException e) {
            closeWithStatus(session, TERMINAL_FAILURE);
            closeAgent(session);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        if (message.getPayloadLength() > MAX_CONTROL_MESSAGE) {
            closeWithStatus(session, CloseStatus.BAD_DATA);
            return;
        }
        TerminalAgentClient.TerminalConnection agent = agentConnection(session);
        if (agent == null) {
            closeUnauthorized(session);
            return;
        }

        JsonNode control;
        try {
            control = objectMapper.readTree(message.getPayload());
        } catch (Exception e) {
            closeWithStatus(session, CloseStatus.BAD_DATA);
            return;
        }
        if (control == null || !control.isObject() || !"resize".equals(control.path("type").asText())) {
            closeWithStatus(session, CloseStatus.BAD_DATA);
            return;
        }
        int cols = control.path("cols").asInt(-1);
        int rows = control.path("rows").asInt(-1);
        if (cols < 1 || cols > 200 || rows < 1 || rows > 100) {
            closeWithStatus(session, CloseStatus.BAD_DATA);
            return;
        }

        byte[] payload = objectMapper.createObjectNode()
                .put("version", "v1")
                .put("type", "resize")
                .put("cols", cols)
                .put("rows", rows)
                .toString()
                .getBytes(StandardCharsets.UTF_8);
        try {
            agent.writeFrame(TerminalAgentClient.FRAME_RESIZE, payload);
        } catch (IOException e) {
            closeWithStatus(session, TERMINAL_FAILURE);
            closeAgent(session);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        closeAgent(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        closeAgent(session);
        try {
            if (session.isOpen()) {
                session.close(TERMINAL_FAILURE);
            }
        } catch (IOException ignored) {
        }
    }

    private void startOutputPump(WebSocketSession session, TerminalAgentClient.TerminalConnection agent) {
        Thread.ofVirtual().name("nexos-terminal-output").start(() -> {
            try {
                while (session.isOpen()) {
                    TerminalAgentClient.Frame frame = agent.readFrame();
                    switch (frame.kind()) {
                        case TerminalAgentClient.FRAME_OUTPUT -> session.sendMessage(new BinaryMessage(frame.payload(), true));
                        case TerminalAgentClient.FRAME_ERROR -> {
                            closeWithStatus(session, TERMINAL_FAILURE);
                            return;
                        }
                        case TerminalAgentClient.FRAME_CLOSE -> {
                            closeWithStatus(session, CloseStatus.NORMAL);
                            return;
                        }
                        default -> {
                            closeWithStatus(session, CloseStatus.BAD_DATA);
                            return;
                        }
                    }
                }
            } catch (IOException e) {
                if (session.isOpen()) {
                    try {
                        session.close(TERMINAL_FAILURE);
                    } catch (IOException ignored) {
                    }
                }
            } finally {
                closeAgent(session);
            }
        });
    }

    private static TerminalAgentClient.TerminalConnection agentConnection(WebSocketSession session) {
        Object value = session.getAttributes().get(TerminalWebSocketHandler.class.getName() + ".agent");
        return value instanceof TerminalAgentClient.TerminalConnection connection ? connection : null;
    }

    private static void closeAgent(WebSocketSession session) {
        TerminalAgentClient.TerminalConnection connection = agentConnection(session);
        if (connection != null) {
            connection.close();
            session.getAttributes().remove(TerminalWebSocketHandler.class.getName() + ".agent");
        }
    }

    private static void sendOpenFrame(WebSocketSession session, int cols, int rows) throws IOException {
        String payload = "{\"version\":\"v1\",\"type\":\"open\",\"cols\":" + cols + ",\"rows\":" + rows + "}";
        session.sendMessage(new TextMessage(payload));
    }

    private static boolean isAllowedRole(TerminalTicket ticket) {
        return "ADMIN".equalsIgnoreCase(ticket.role());
    }

    private static boolean matchesSourceIp(WebSocketSession session, TerminalTicket ticket) {
        InetSocketAddress remote = session.getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            return false;
        }
        return ticket.sourceIp().equals(remote.getAddress().getHostAddress());
    }

    private static void closeUnauthorized(WebSocketSession session) throws IOException {
        closeWithStatus(session, AUTHENTICATION_FAILED);
    }

    private static void closeWithStatus(WebSocketSession session, CloseStatus status) {
        if (session.isOpen()) {
            try {
                session.close(status);
            } catch (IOException ignored) {
            }
        }
    }
}
