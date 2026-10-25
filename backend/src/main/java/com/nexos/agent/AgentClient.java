package com.nexos.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.Iterator;
import java.util.UUID;

/**
 * Small, fail-closed client for the local nexos-agent JSON RPC protocol.
 * It deliberately supports Unix domain sockets only; there is no TCP fallback.
 */
@Component
public class AgentClient {
    private static final String PROTOCOL_VERSION = "v1";
    private static final int MAX_REQUEST_BYTES = 64 * 1024;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration MOUNT_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration POWER_TIMEOUT = Duration.ofSeconds(20);
    private static final String DEFAULT_SOCKET = "/run/nexos-agent.sock";

    private final ObjectMapper objectMapper;
    private final String socketPath;
    private final Duration timeout;

    public AgentClient(
            ObjectMapper objectMapper,
            @Value("${nexos.agent.socket:" + DEFAULT_SOCKET + "}") String socketPath,
            @Value("${nexos.agent.timeout-ms:5000}") long timeoutMs) {
        this.objectMapper = objectMapper;
        this.socketPath = validateSocketPath(socketPath);
        this.timeout = validateTimeout(timeoutMs);
    }

    public boolean ping() {
        JsonNode data = call("ping", "system", "Viewer", objectMapper.createObjectNode());
        return data.path("pong").asBoolean(false);
    }

    public JsonNode restartService(String userId, String role, String service) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("role is required");
        }
        var payload = objectMapper.createObjectNode().put("service", service);
        return call("service.restart", userId, role, payload);
    }

    public JsonNode unmount(String userId, String role, String device, String mountName, String filesystem) {
        if (userId == null || userId.isBlank()) throw new IllegalArgumentException("userId is required");
        if (role == null || role.isBlank()) throw new IllegalArgumentException("role is required");
        var payload = objectMapper.createObjectNode().put("device", device).put("mountName", mountName).put("filesystem", filesystem);
        return call("unmount", userId, role, payload, MOUNT_TIMEOUT);
    }

    public JsonNode reboot(String userId, String role) {
        if (userId == null || userId.isBlank()) throw new IllegalArgumentException("userId is required");
        if (role == null || role.isBlank()) throw new IllegalArgumentException("role is required");
        return call("system.reboot", userId, role, objectMapper.createObjectNode(), POWER_TIMEOUT);
    }

    public JsonNode shutdown(String userId, String role) {
        if (userId == null || userId.isBlank()) throw new IllegalArgumentException("userId is required");
        if (role == null || role.isBlank()) throw new IllegalArgumentException("role is required");
        return call("system.shutdown", userId, role, objectMapper.createObjectNode(), POWER_TIMEOUT);
    }

    public JsonNode configureNetwork(String userId, String role, String interfaceName, String method, String address, String gateway, Boolean up) {
        if (userId == null || userId.isBlank()) throw new IllegalArgumentException("userId is required");
        if (role == null || role.isBlank()) throw new IllegalArgumentException("role is required");
        var payload = objectMapper.createObjectNode()
                .put("interface", interfaceName)
                .put("method", method);
        if (address != null) payload.put("address", address);
        if (gateway != null) payload.put("gateway", gateway);
        if (up != null) payload.put("up", up);
        return call("network.configure", userId, role, payload, MOUNT_TIMEOUT);
    }

    public JsonNode mount(String userId, String role, String device, String mountName, String filesystem) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("role is required");
        }
        var payload = objectMapper.createObjectNode()
                .put("device", device)
                .put("mountName", mountName)
                .put("filesystem", filesystem);
        return call("mount", userId, role, payload, MOUNT_TIMEOUT);
    }

    public JsonNode call(String action, String userId, String role, JsonNode payload) {
        return call(action, userId, role, payload, timeout);
    }

    private JsonNode call(String action, String userId, String role, JsonNode payload, Duration operationTimeout) {
        if (action == null || action.isBlank() || action.length() > 128) {
            throw new IllegalArgumentException("invalid action");
        }
        if (userId == null || userId.isBlank() || userId.length() > 128) {
            throw new IllegalArgumentException("invalid userId");
        }
        if (role == null || role.isBlank() || role.length() > 32) {
            throw new IllegalArgumentException("invalid role");
        }
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("payload must be an object");
        }

        var request = objectMapper.createObjectNode()
                .put("version", PROTOCOL_VERSION)
                .put("requestId", UUID.randomUUID().toString())
                .put("userId", userId)
                .put("role", role)
                .put("action", action)
                .set("payload", payload);

        final byte[] requestBytes;
        try {
            requestBytes = objectMapper.writeValueAsBytes(request);
        } catch (IOException e) {
            throw new AgentException("failed to encode agent request", e);
        }
        if (requestBytes.length > MAX_REQUEST_BYTES) {
            throw new IllegalArgumentException("agent request exceeds size limit");
        }

        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(socketPath));
            writeFully(channel, requestBytes);
            channel.shutdownOutput();
            byte[] responseBytes = readBounded(channel, MAX_RESPONSE_BYTES, operationTimeout);
            return parseResponse(responseBytes, request.path("requestId").asText());
        } catch (AgentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new AgentUnavailableException("nexos-agent is unavailable", e);
        }
    }

    private JsonNode parseResponse(byte[] bytes, String requestId) {
        final JsonNode response;
        try {
            response = objectMapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(bytes);
        } catch (IOException e) {
            throw new AgentException("invalid response from nexos-agent", e);
        }
        if (response == null || !response.isObject()) {
            throw new AgentException("invalid response from nexos-agent");
        }
        if (!PROTOCOL_VERSION.equals(response.path("version").asText())) {
            throw new AgentException("unsupported agent response version");
        }
        if (!requestId.equals(response.path("requestId").asText())) {
            throw new AgentException("agent response requestId mismatch");
        }
        if (!response.path("ok").isBoolean()) {
            throw new AgentException("invalid agent response status");
        }
        if (!response.path("ok").asBoolean()) {
            String code = response.path("error").path("code").asText("INTERNAL_ERROR");
            String message = response.path("error").path("message").asText("agent operation failed");
            throw new AgentException("agent error [" + code + "]: " + message);
        }
        return response.path("data");
    }

    private static void writeFully(SocketChannel channel, byte[] bytes) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    /**
     * Reads without blocking past the configured deadline. SocketChannel has no
     * portable read timeout, so the channel is switched to non-blocking mode and
     * a Selector supplies the timeout boundary.
     */
    private static byte[] readBounded(SocketChannel channel, int maxBytes, Duration timeout) throws IOException {
        channel.configureBlocking(false);
        long deadline = System.nanoTime() + timeout.toNanos();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteBuffer buffer = ByteBuffer.allocate(4096);

        try (Selector selector = Selector.open()) {
            channel.register(selector, SelectionKey.OP_READ);
            while (true) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0) {
                    throw new IOException("agent response timeout");
                }
                long timeoutMillis = Math.max(1, (remainingNanos + 999_999) / 1_000_000);
                if (selector.select(timeoutMillis) == 0) {
                    throw new IOException("agent response timeout");
                }

                Iterator<SelectionKey> keys = selector.selectedKeys().iterator();
                while (keys.hasNext()) {
                    SelectionKey key = keys.next();
                    keys.remove();
                    if (!key.isReadable()) {
                        continue;
                    }

                    int read = channel.read(buffer);
                    if (read < 0) {
                        return out.toByteArray();
                    }
                    if (read == 0) {
                        continue;
                    }

                    buffer.flip();
                    if (out.size() + buffer.remaining() > maxBytes) {
                        throw new IOException("agent response exceeds size limit");
                    }
                    while (buffer.hasRemaining()) {
                        out.write(buffer.get());
                    }
                    buffer.clear();
                }
            }
        }
    }

    private static String validateSocketPath(String value) {
        if (value == null || value.isBlank() || value.length() > 108 || !value.startsWith("/")) {
            throw new IllegalArgumentException("nexos.agent.socket must be an absolute Unix socket path");
        }
        return value;
    }

    private static Duration validateTimeout(long timeoutMs) {
        if (timeoutMs < 100 || timeoutMs > 30_000) {
            throw new IllegalArgumentException("nexos.agent.timeout-ms must be between 100 and 30000");
        }
        return Duration.ofMillis(timeoutMs);
    }
}
