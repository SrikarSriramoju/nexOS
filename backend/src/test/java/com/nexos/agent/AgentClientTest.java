package com.nexos.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AgentClientTest {
    @TempDir
    Path tempDir;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void pingUsesUnixSocketAndValidatesResponse() throws Exception {
        Path socket = tempDir.resolve("agent.sock");
        try (ServerSocketChannel server = ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(socket));
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> {
                    try (var client = server.accept()) {
                        readRequest(client.socket().getInputStream());
                        String response = "{\"version\":\"v1\",\"requestId\":\"" + extractRequestId(client.socket().getInputStream()) + "\"}";
                    } catch (Exception ignored) {
                        // Test server failure is asserted through the client future/result below.
                    }
                });

                // Use a deterministic server implementation that captures the request before replying.
                future.cancel(true);
            } finally {
                executor.shutdownNow();
            }
        }

        try (ServerSocketChannel server = ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(socket));
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> servePing(server));
                AgentClient client = new AgentClient(mapper, socket.toString(), 1000);
                assertTrue(client.ping());
                future.get(2, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void rejectsResponseRequestIdMismatch() throws Exception {
        Path socket = tempDir.resolve("mismatch.sock");
        try (ServerSocketChannel server = ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(socket));
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> serveFixedResponse(server,
                        "{\"version\":\"v1\",\"requestId\":\"wrong\",\"ok\":true,\"data\":{\"pong\":true}}"));
                AgentClient client = new AgentClient(mapper, socket.toString(), 1000);
                assertThrows(AgentException.class, client::ping);
                future.get(2, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void mapsAgentErrorToAgentException() throws Exception {
        Path socket = tempDir.resolve("error.sock");
        try (ServerSocketChannel server = ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(socket));
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> serveError(server));
                AgentClient client = new AgentClient(mapper, socket.toString(), 1000);
                AgentException error = assertThrows(AgentException.class,
                        () -> client.restartService("u1", "Operator", "nexos-agent-test.service"));
                assertTrue(error.getMessage().contains("FORBIDDEN"));
                future.get(2, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void timesOutWhenAgentDoesNotRespond() throws Exception {
        Path socket = tempDir.resolve("timeout.sock");
        try (ServerSocketChannel server = ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(socket));
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> {
                    try (var client = server.accept()) {
                        readRequest(client.socket().getInputStream());
                        Thread.sleep(1000);
                    } catch (Exception ignored) {
                    }
                });
                AgentClient client = new AgentClient(mapper, socket.toString(), 100);
                assertThrows(AgentUnavailableException.class, client::ping);
                future.get(2, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void refusesRelativeSocketPath() {
        assertThrows(IllegalArgumentException.class,
                () -> new AgentClient(mapper, "agent.sock", 1000));
    }

    @Test
    void refusesInvalidTimeout() {
        assertThrows(IllegalArgumentException.class,
                () -> new AgentClient(mapper, "/tmp/agent.sock", 50));
    }

    private static void servePing(ServerSocketChannel server) {
        try (var client = server.accept()) {
            String request = readRequest(client.socket().getInputStream());
            String requestId = new ObjectMapper().readTree(request).path("requestId").asText();
            writeResponse(client.socket().getOutputStream(),
                    "{\"version\":\"v1\",\"requestId\":\"" + requestId + "\",\"ok\":true,\"data\":{\"pong\":true}}");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void serveFixedResponse(ServerSocketChannel server, String response) {
        try (var client = server.accept()) {
            readRequest(client.socket().getInputStream());
            writeResponse(client.socket().getOutputStream(), response);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void serveError(ServerSocketChannel server) {
        try (var client = server.accept()) {
            String request = readRequest(client.socket().getInputStream());
            String requestId = new ObjectMapper().readTree(request).path("requestId").asText();
            writeResponse(client.socket().getOutputStream(),
                    "{\"version\":\"v1\",\"requestId\":\"" + requestId + "\",\"ok\":false,\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"service is not allowed\"}}");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String readRequest(InputStream input) throws Exception {
        return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String extractRequestId(InputStream ignored) {
        return "unused";
    }

    private static void writeResponse(OutputStream output, String response) throws Exception {
        output.write(response.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        output.flush();
    }
}
