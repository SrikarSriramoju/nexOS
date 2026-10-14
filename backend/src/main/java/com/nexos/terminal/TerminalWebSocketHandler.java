package com.nexos.terminal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.audit.AuditLogService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class TerminalWebSocketHandler extends BinaryWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(TerminalWebSocketHandler.class);
    private static final int MAX_FRAME = 64 * 1024;
    private static final int MAX_COLS = 200;
    private static final int MAX_ROWS = 100;
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(15);
    private static final Duration RESUME_GRACE = Duration.ofSeconds(30);

    private final TerminalTicketService tickets;
    private final ObjectMapper mapper;
    private final AuditLogService audit;
    @Value("${nexos.terminal.socket:/run/nexos-terminal.sock}")
    private String socketPath;

    private final Map<String, SessionBridge> active = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession websocket) {
        String ticketValue = query(websocket.getUri() == null ? null : websocket.getUri().getQuery(), "ticket");
        TerminalTicketService.Ticket ticket = tickets.consume(ticketValue);
        if (ticket == null || !"ADMIN".equals(ticket.role()) || !ticket.sourceIp().equals(source(websocket))) {
            log.warn("Rejected terminal WebSocket ticket");
            closeQuietly(websocket, CloseStatus.POLICY_VIOLATION);
            return;
        }

        if (ticket.resumeSessionId() != null && !ticket.resumeSessionId().isBlank()) {
            SessionBridge existing = active.get(ticket.resumeSessionId());
            if (existing != null && existing.resume(ticket.userId(), websocket)) {
                return;
            }
            closeQuietly(websocket, CloseStatus.POLICY_VIOLATION);
            return;
        }

        if (active.values().stream().filter(session -> session.userId.equals(ticket.userId())).count() >= 4) {
            closeQuietly(websocket, CloseStatus.POLICY_VIOLATION);
            return;
        }

        SessionBridge bridge = new SessionBridge(ticket, websocket);
        try {
            bridge.open();
            active.put(bridge.sessionId, bridge);
            bridge.sendSessionMetadata();
            audit.record(ticket.userId(), source(websocket), "terminal.open", bridge.sessionId, "success", Map.of());
        } catch (Exception ex) {
            log.warn("Terminal agent session could not be opened", ex);
            bridge.closeAgent();
            closeQuietly(websocket, CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession websocket, BinaryMessage message) {
        SessionBridge bridge = findByWebsocket(websocket);
        if (bridge == null || bridge.websocket != websocket) {
            return;
        }
        try {
            var payload = message.getPayload().slice();
            byte[] bytes = new byte[payload.remaining()];
            payload.get(bytes);
            bridge.forward(bytes);
        } catch (IOException ex) {
            bridge.closeNow("write_failed");
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession websocket, TextMessage message) {
        SessionBridge bridge = findByWebsocket(websocket);
        if (bridge != null) {
            bridge.closeNow("text_frames_not_allowed");
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession websocket, CloseStatus status) {
        active.values().stream()
                .filter(session -> session.websocket == websocket)
                .findFirst()
                .ifPresent(SessionBridge::detach);
    }

    @Override
    public void handleTransportError(WebSocketSession websocket, Throwable exception) {
        afterConnectionClosed(websocket, CloseStatus.SERVER_ERROR);
    }

    private SessionBridge findByWebsocket(WebSocketSession websocket) {
        return active.values().stream()
                .filter(session -> session.websocket == websocket)
                .findFirst()
                .orElse(null);
    }

    @Scheduled(fixedDelay = 30_000)
    void reapExpiredSessions() {
        Instant now = Instant.now();
        for (SessionBridge bridge : active.values()) {
            if (Duration.between(bridge.lastActivity, now).compareTo(IDLE_TIMEOUT) > 0
                    || (bridge.websocket == null && bridge.detachedAt != null
                    && Duration.between(bridge.detachedAt, now).compareTo(RESUME_GRACE) > 0)) {
                bridge.closeNow("expired");
            }
        }
    }

    @PreDestroy
    void closeAll() {
        for (SessionBridge bridge : active.values()) {
            bridge.closeNow("server_shutdown");
        }
        active.clear();
    }

    private final class SessionBridge {
        private final Long userId;
        private final String username;
        private final String role;
        private final String requestId = UUID.randomUUID().toString();
        private volatile WebSocketSession websocket;
        private volatile Instant lastActivity = Instant.now();
        private volatile Instant detachedAt;
        private volatile String sessionId;
        private volatile SocketChannel channel;
        private volatile DataOutputStream agentOutput;
        private final String sourceIp;
        private volatile boolean closed;

        private SessionBridge(TerminalTicketService.Ticket ticket, WebSocketSession websocket) {
            this.userId = ticket.userId();
            this.username = ticket.username();
            this.role = ticket.role();
            this.websocket = websocket;
            this.sourceIp = source(websocket);
        }

        private synchronized void open() throws IOException {
            channel = SocketChannel.open(UnixDomainSocketAddress.of(socketPath));
            DataInputStream input = new DataInputStream(Channels.newInputStream(channel));
            agentOutput = new DataOutputStream(Channels.newOutputStream(channel));

            JsonNode payload = mapper.createObjectNode().put("cols", 120).put("rows", 40);
            JsonNode request = mapper.createObjectNode()
                    .put("version", "v1")
                    .put("requestId", requestId)
                    .put("userId", userId.toString())
                    .put("role", "Admin")
                    .put("action", "terminal.open")
                    .set("payload", payload);
            writeLengthPrefixed(agentOutput, mapper.writeValueAsBytes(request));

            byte[] responseBytes = readLengthPrefixed(input);
            JsonNode response = mapper.readTree(responseBytes);
            if (response == null || !response.path("ok").asBoolean(false)
                    || !requestId.equals(response.path("requestId").asText())) {
                throw new IOException("agent rejected terminal session");
            }
            sessionId = response.path("data").path("sessionId").asText();
            if (sessionId.isBlank() || sessionId.length() > 128) {
                throw new IOException("agent returned an invalid terminal session");
            }
            Thread.startVirtualThread(this::readAgent);
        }

        private synchronized boolean resume(Long requestedUserId, WebSocketSession replacement) {
            if (closed || websocket != null || !userId.equals(requestedUserId)
                    || detachedAt == null || Duration.between(detachedAt, Instant.now()).compareTo(RESUME_GRACE) > 0) {
                return false;
            }
            websocket = replacement;
            detachedAt = null;
            lastActivity = Instant.now();
            try {
                sendSessionMetadata();
                return true;
            } catch (IOException ex) {
                closeNow("resume_failed");
                return false;
            }
        }

        private synchronized void sendSessionMetadata() throws IOException {
            if (websocket != null && websocket.isOpen()) {
                websocket.sendMessage(new TextMessage(mapper.createObjectNode()
                        .put("type", "session")
                        .put("sessionId", sessionId)
                        .toString()));
            }
        }

        private void readAgent() {
            try {
                DataInputStream input = new DataInputStream(Channels.newInputStream(channel));
                while (!closed) {
                    int type = input.readUnsignedByte();
                    int length = input.readInt();
                    if (length < 0 || length > MAX_FRAME) {
                        throw new IOException("agent frame too large");
                    }
                    byte[] payload = input.readNBytes(length);
                    if (payload.length != length) {
                        throw new IOException("truncated agent frame");
                    }
                    if (type == 1) {
                        WebSocketSession current = websocket;
                        if (current != null && current.isOpen()) {
                            synchronized (current) {
                                current.sendMessage(new BinaryMessage(frame(type, payload)));
                            }
                        }
                    } else if (type == 4) {
                        WebSocketSession current = websocket;
                        if (current != null && current.isOpen()) {
                            synchronized (current) {
                                current.sendMessage(new BinaryMessage(frame(type, payload)));
                            }
                        }
                        closeNow("shell_exit");
                        return;
                    } else {
                        throw new IOException("unknown agent frame");
                    }
                }
            } catch (Exception ignored) {
                if (!closed) {
                    closeNow("agent_disconnect");
                }
            }
        }

        private synchronized void forward(byte[] frame) throws IOException {
            if (frame.length < 5 || frame.length > MAX_FRAME + 5) {
                throw new IOException("invalid terminal frame");
            }
            int type = Byte.toUnsignedInt(frame[0]);
            int length = ByteBuffer.wrap(frame, 1, 4).getInt();
            if (length < 0 || length > MAX_FRAME || length != frame.length - 5) {
                throw new IOException("invalid terminal frame length");
            }
            if (type != 1 && type != 2 && type != 3) {
                throw new IOException("unknown terminal frame");
            }
            if (type == 3 && length != 0) {
                throw new IOException("invalid close frame");
            }
            if (type == 2) {
                JsonNode resize = mapper.readTree(frame, 5, length);
                if (resize == null || !resize.isObject() || !onlyFields(resize, Set.of("cols", "rows"))) {
                    throw new IOException("invalid resize frame");
                }
                int cols = resize.path("cols").asInt(0);
                int rows = resize.path("rows").asInt(0);
                if (cols < 1 || cols > MAX_COLS || rows < 1 || rows > MAX_ROWS) {
                    throw new IOException("invalid resize dimensions");
                }
            }
            if (agentOutput == null) {
                throw new IOException("agent stream unavailable");
            }
            agentOutput.write(frame);
            agentOutput.flush();
            lastActivity = Instant.now();
            if (type == 3) {
                closeNow("client_close");
            }
        }

        private synchronized void detach() {
            if (!closed && websocket != null) {
                websocket = null;
                detachedAt = Instant.now();
            }
        }

        private synchronized void closeNow(String reason) {
            if (closed) {
                return;
            }
            closed = true;
            WebSocketSession current = websocket;
            websocket = null;
            if (agentOutput != null) {
                try {
                    agentOutput.write(frame(3, new byte[0]));
                    agentOutput.flush();
                } catch (IOException ignored) {
                    // The agent may already have closed the stream.
                }
            }
            closeAgent();
            if (sessionId != null) {
                active.remove(sessionId, this);
            audit.record(userId, sourceIp, "terminal.close", sessionId, "success", Map.of("reason", reason));
            }
            if (current != null && current.isOpen()) {
                closeQuietly(current, CloseStatus.NORMAL);
            }
        }

        private void closeAgent() {
            SocketChannel current = channel;
            channel = null;
            if (current != null) {
                try {
                    current.close();
                } catch (IOException ignored) {
                    // Best-effort cleanup.
                }
            }
        }
    }

    private static byte[] frame(int type, byte[] payload) {
        ByteBuffer buffer = ByteBuffer.allocate(5 + payload.length);
        buffer.put((byte) type).putInt(payload.length).put(payload);
        return buffer.array();
    }

    private static void writeLengthPrefixed(DataOutputStream output, byte[] payload) throws IOException {
        if (payload.length == 0 || payload.length > MAX_FRAME) {
            throw new IOException("invalid framed payload");
        }
        output.writeInt(payload.length);
        output.write(payload);
        output.flush();
    }

    private static byte[] readLengthPrefixed(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length <= 0 || length > MAX_FRAME) {
            throw new IOException("invalid framed response");
        }
        byte[] payload = input.readNBytes(length);
        if (payload.length != length) {
            throw new IOException("truncated framed response");
        }
        return payload;
    }

    private static boolean onlyFields(JsonNode object, Set<String> allowed) {
        Set<String> fields = new HashSet<>();
        object.fieldNames().forEachRemaining(fields::add);
        return allowed.containsAll(fields);
    }

    private static String query(String query, String key) {
        if (query == null) {
            return null;
        }
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2 && pair[0].equals(key)) {
                return pair[1];
            }
        }
        return null;
    }

    private static String source(WebSocketSession session) {
        if (session == null || session.getRemoteAddress() == null) {
            return "unknown";
        }
        if (session.getRemoteAddress() instanceof InetSocketAddress address && address.getAddress() != null) {
            return address.getAddress().getHostAddress();
        }
        return session.getRemoteAddress().toString();
    }

    private static void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            if (session != null && session.isOpen()) {
                session.close(status);
            }
        } catch (IOException ignored) {
            // Best effort close.
        }
    }
}
