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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

@Component
@RequiredArgsConstructor
public class TerminalWebSocketHandler extends BinaryWebSocketHandler {
    static final String TICKET_ATTRIBUTE = TerminalTicketHandshakeInterceptor.class.getName() + ".ticket";
    static final int MAX_SESSIONS_PER_USER = 4;
    private static final Logger log = LoggerFactory.getLogger(TerminalWebSocketHandler.class);
    private static final int MAX_FRAME = 64 * 1024;
    private static final int MAX_COLS = 200;
    private static final int MAX_ROWS = 100;
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(15);
    private static final Duration RESUME_GRACE = Duration.ofSeconds(30);

    private final ObjectMapper mapper;
    private final AuditLogService audit;
    @Value("${nexos.terminal.socket:/run/nexos-terminal.sock}")
    private String socketPath;

    private final Map<String, SessionBridge> active = new ConcurrentHashMap<>();
    private final Set<SessionBridge> pendingBridges = ConcurrentHashMap.newKeySet();
    private final Object quotaLock = new Object();
    private final Map<Long, Integer> userSessionCounts = new HashMap<>();
    private volatile boolean shuttingDown = false;
    private Consumer<SessionBridge> registrationHook;

    @FunctionalInterface
    interface AgentConnector {
        void connect(SessionBridge bridge) throws IOException;
    }

    private AgentConnector agentConnector = bridge -> bridge.open();

    void setAgentConnector(AgentConnector connector) {
        this.agentConnector = connector != null ? connector : (bridge -> bridge.open());
    }

    void setRegistrationHook(Consumer<SessionBridge> hook) {
        this.registrationHook = hook;
    }

    boolean isShuttingDown() {
        return shuttingDown;
    }

    boolean tryAcquireSession(Long userId) {
        synchronized (quotaLock) {
            if (shuttingDown) {
                return false;
            }
            int current = userSessionCounts.getOrDefault(userId, 0);
            if (current >= MAX_SESSIONS_PER_USER) {
                return false;
            }
            userSessionCounts.put(userId, current + 1);
            return true;
        }
    }

    void releaseSession(Long userId) {
        synchronized (quotaLock) {
            Integer current = userSessionCounts.get(userId);
            if (current == null) {
                return;
            }
            if (current <= 1) {
                userSessionCounts.remove(userId);
            } else {
                userSessionCounts.put(userId, current - 1);
            }
        }
    }

    int getUserSessionCount(Long userId) {
        synchronized (quotaLock) {
            return userSessionCounts.getOrDefault(userId, 0);
        }
    }

    int getActiveSessionCount() {
        return active.size();
    }

    SessionBridge getActiveSession(String sessionId) {
        return active.get(sessionId);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession websocket) {
        if (shuttingDown) {
            log.warn("Rejected terminal WebSocket connection during server shutdown");
            closeQuietly(websocket, CloseStatus.SERVICE_RESTARTED);
            return;
        }

        Object ticketValue = websocket.getAttributes().get(TerminalWebSocketHandler.TICKET_ATTRIBUTE);
        TerminalTicketService.Ticket ticket = ticketValue instanceof TerminalTicketService.Ticket value ? value : null;
        if (ticket == null || !"ADMIN".equals(ticket.role()) || !source(websocket).equals(ticket.sourceIp())) {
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

        if (!tryAcquireSession(ticket.userId())) {
            log.warn("Rejected terminal session for user {} exceeding limit of {}", ticket.userId(), MAX_SESSIONS_PER_USER);
            closeQuietly(websocket, shuttingDown ? CloseStatus.SERVICE_RESTARTED : CloseStatus.POLICY_VIOLATION);
            return;
        }

        SessionBridge bridge = new SessionBridge(ticket, websocket);
        pendingBridges.add(bridge);
        try {
            if (shuttingDown || bridge.isClosed()) {
                bridge.abortSetup(CloseStatus.SERVICE_RESTARTED);
                return;
            }

            agentConnector.connect(bridge);

            if (bridge.sessionId == null || bridge.sessionId.isBlank() || bridge.sessionId.length() > 128) {
                throw new IOException("agent returned an invalid terminal session");
            }

            if (bridge.isClosed() || shuttingDown) {
                bridge.abortSetup(shuttingDown ? CloseStatus.SERVICE_RESTARTED : CloseStatus.SERVER_ERROR);
                return;
            }

            active.put(bridge.sessionId, bridge);
            if (registrationHook != null) {
                registrationHook.accept(bridge);
            }

            synchronized (bridge) {
                if (bridge.isClosed() || shuttingDown) {
                    active.remove(bridge.sessionId, bridge);
                    bridge.abortSetup(shuttingDown ? CloseStatus.SERVICE_RESTARTED : CloseStatus.SERVER_ERROR);
                    return;
                }
                bridge.sendSessionMetadata();
                bridge.markOpened();
                audit.record(ticket.userId(), source(websocket), "terminal.open", bridge.sessionId, "success", Map.of());
                bridge.startPumping();
            }
        } catch (Exception ex) {
            log.warn("Terminal agent session could not be opened", ex);
            bridge.abortSetup(shuttingDown ? CloseStatus.SERVICE_RESTARTED : CloseStatus.SERVER_ERROR);
        } catch (Error err) {
            log.error("Fatal error during terminal agent session setup", err);
            try {
                bridge.abortSetup(CloseStatus.SERVER_ERROR);
            } catch (Throwable cleanupEx) {
                err.addSuppressed(cleanupEx);
            }
            throw err;
        } finally {
            pendingBridges.remove(bridge);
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
        if (shuttingDown) {
            return;
        }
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
        synchronized (quotaLock) {
            shuttingDown = true;
        }
        for (SessionBridge bridge : pendingBridges) {
            bridge.abortSetup(CloseStatus.SERVICE_RESTARTED);
        }
        pendingBridges.clear();
        for (SessionBridge bridge : active.values()) {
            bridge.closeNow("server_shutdown");
        }
        active.clear();
        synchronized (quotaLock) {
            userSessionCounts.clear();
        }
    }

    final class SessionBridge {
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
        private final AtomicBoolean quotaReleased = new AtomicBoolean(false);
        private volatile boolean auditOpened;

        void releaseQuotaOnce() {
            if (quotaReleased.compareAndSet(false, true)) {
                releaseSession(userId);
            }
        }

        void markOpened() {
            this.auditOpened = true;
        }

        boolean isAuditOpened() {
            return auditOpened;
        }

        boolean isClosed() {
            return closed;
        }

        SessionBridge(TerminalTicketService.Ticket ticket, WebSocketSession websocket) {
            this.userId = ticket.userId();
            this.username = ticket.username();
            this.role = ticket.role();
            this.websocket = websocket;
            this.sourceIp = source(websocket);
        }

        private void open() throws IOException {
            if (closed || shuttingDown) {
                throw new IOException("session closed before open");
            }
            SocketChannel sc = SocketChannel.open(UnixDomainSocketAddress.of(socketPath));
            channel = sc;
            if (closed || shuttingDown) {
                closeAgent();
                throw new IOException("session closed during open");
            }
            DataInputStream input = new DataInputStream(Channels.newInputStream(sc));
            DataOutputStream output = new DataOutputStream(Channels.newOutputStream(sc));
            agentOutput = output;

            JsonNode payload = mapper.createObjectNode().put("cols", 120).put("rows", 40);
            JsonNode request = mapper.createObjectNode()
                    .put("version", "v1")
                    .put("requestId", requestId)
                    .put("userId", userId.toString())
                    .put("role", "Admin")
                    .put("action", "terminal.open")
                    .set("payload", payload);
            writeLengthPrefixed(output, mapper.writeValueAsBytes(request));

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
        }

        private synchronized void startPumping() {
            if (!closed && !shuttingDown && channel != null) {
                Thread.startVirtualThread(this::readAgent);
            }
        }

        private synchronized boolean resume(Long requestedUserId, WebSocketSession replacement) {
            if (closed || shuttingDown || websocket != null || !userId.equals(requestedUserId)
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
                sendSynchronized(websocket, new TextMessage(mapper.createObjectNode()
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
                            try {
                                sendSynchronized(current, new BinaryMessage(frame(type, payload)));
                            } catch (IOException ex) {
                                detach();
                            }
                        }
                    } else if (type == 4) {
                        WebSocketSession current = websocket;
                        if (current != null && current.isOpen()) {
                            try {
                                sendSynchronized(current, new BinaryMessage(frame(type, payload)));
                            } catch (IOException ignored) {
                            }
                        }
                        closeNow("shell_exit");
                        return;
                    } else {
                        throw new IOException("unknown agent frame");
                    }
                }
            } catch (Exception ex) {
                if (!closed) {
                    log.warn("Terminal agent stream ended session={} reason={}", sessionId,
                            ex.getClass().getSimpleName());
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

        void setSessionId(String sessionId) {
            this.sessionId = sessionId;
        }

        String getSessionId() {
            return sessionId;
        }

        synchronized void abortSetup(CloseStatus status) {
            if (closed) {
                return;
            }
            closed = true;
            if (sessionId != null) {
                active.remove(sessionId, this);
            }
            if (agentOutput != null) {
                try {
                    agentOutput.write(frame(3, new byte[0]));
                    agentOutput.flush();
                } catch (IOException ignored) {
                    // The agent may already have closed the stream.
                }
            }
            closeAgent();
            releaseQuotaOnce();
            WebSocketSession current = websocket;
            websocket = null;
            if (current != null && current.isOpen()) {
                closeQuietly(current, status);
            }
        }

        synchronized void closeNow(String reason) {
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
            releaseQuotaOnce();
            if (sessionId != null) {
                active.remove(sessionId, this);
                if (auditOpened) {
                    audit.record(
                            userId,
                            sourceIp,
                            "terminal.close",
                            sessionId,
                            auditOutcomeForCloseReason(reason),
                            Map.of("reason", reason)
                    );
                }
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

    static void sendSynchronized(WebSocketSession session, org.springframework.web.socket.WebSocketMessage<?> message)
            throws IOException {
        synchronized (session) {
            session.sendMessage(message);
        }
    }

    static String auditOutcomeForCloseReason(String reason) {
        return switch (reason) {
            case "shell_exit", "client_close" -> "success";
            case "expired", "server_shutdown" -> "interrupted";
            case "write_failed",
                 "text_frames_not_allowed",
                 "resume_failed",
                 "agent_disconnect" -> "failed";
            default -> "failed";
        };
    }
}
