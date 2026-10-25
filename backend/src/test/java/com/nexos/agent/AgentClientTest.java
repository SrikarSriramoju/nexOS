package com.nexos.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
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
        try (ServerSocketChannel server = openServer(socket)) {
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
    void mountSendsExpectedAgentActionAndReturnsData() throws Exception {
        Path socket = tempDir.resolve("mount.sock");
        try (ServerSocketChannel server = openServer(socket)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> serveMount(server));
                AgentClient client = new AgentClient(mapper, socket.toString(), 1000);
                JsonNode data = client.mount("alice", "Admin",
                        "/dev/disk/by-id/usb-test", "usb-test", "vfat");
                assertTrue(data.path("mounted").asBoolean());
                future.get(2, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void rejectsResponseRequestIdMismatch() throws Exception {
        Path socket = tempDir.resolve("mismatch.sock");
        try (ServerSocketChannel server = openServer(socket)) {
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
    void rejectsTrailingAgentResponseJson() throws Exception {
        Path socket = tempDir.resolve("trailing.sock");
        try (ServerSocketChannel server = openServer(socket)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> serveTrailingResponse(server));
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
        try (ServerSocketChannel server = openServer(socket)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> serveError(server));
                AgentException error = assertThrows(AgentException.class,
                        () -> new AgentClient(mapper, socket.toString(), 1000)
                                .restartService("u1", "Operator", "nexos-agent-test.service"));
                assertTrue(error.getMessage().contains("FORBIDDEN"),
                        "Unexpected error: " + error.getMessage());
                future.get(2, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void timesOutWhenAgentDoesNotRespond() throws Exception {
        Path socket = tempDir.resolve("timeout.sock");
        try (ServerSocketChannel server = openServer(socket)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> {
                    try (var client = server.accept();
                         InputStream input = Channels.newInputStream(client)) {
                        readRequest(input);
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

    private static ServerSocketChannel openServer(Path socket) throws Exception {
        ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        server.bind(UnixDomainSocketAddress.of(socket));
        return server;
    }

    private static void serveMount(ServerSocketChannel server) {
        try (var client = server.accept();
             InputStream input = Channels.newInputStream(client);
             OutputStream output = Channels.newOutputStream(client)) {
            String request = readRequest(input);
            JsonNode node = new ObjectMapper().readTree(request);
            assertEquals("mount", node.path("action").asText());
            assertEquals("Admin", node.path("role").asText());
            assertEquals("/dev/disk/by-id/usb-test", node.path("payload").path("device").asText());
            assertEquals("usb-test", node.path("payload").path("mountName").asText());
            assertEquals("vfat", node.path("payload").path("filesystem").asText());
            writeResponse(output, "{\"version\":\"v1\",\"requestId\":\"" +
                    node.path("requestId").asText() +
                    "\",\"ok\":true,\"data\":{\"mounted\":true}}");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void servePing(ServerSocketChannel server) {
        try (var client = server.accept();
             InputStream input = Channels.newInputStream(client);
             OutputStream output = Channels.newOutputStream(client)) {
            String request = readRequest(input);
            String requestId = new ObjectMapper().readTree(request).path("requestId").asText();
            writeResponse(output,
                    "{\"version\":\"v1\",\"requestId\":\"" + requestId + "\",\"ok\":true,\"data\":{\"pong\":true}}");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void serveFixedResponse(ServerSocketChannel server, String response) {
        try (var client = server.accept();
             InputStream input = Channels.newInputStream(client);
             OutputStream output = Channels.newOutputStream(client)) {
            String request = readRequest(input);
            writeResponse(output, response);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void serveTrailingResponse(ServerSocketChannel server) {
        try (var client = server.accept();
             InputStream input = Channels.newInputStream(client);
             OutputStream output = Channels.newOutputStream(client)) {
            String request = readRequest(input);
            String requestId = new ObjectMapper().readTree(request).path("requestId").asText();
            writeResponse(output, "{\"version\":\"v1\",\"requestId\":\"" + requestId
                    + "\",\"ok\":true,\"data\":{}}{}");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void serveError(ServerSocketChannel server) {
        try (var client = server.accept();
             InputStream input = Channels.newInputStream(client);
             OutputStream output = Channels.newOutputStream(client)) {
            String request = readRequest(input);
            String requestId = new ObjectMapper().readTree(request).path("requestId").asText();
            writeResponse(output,
                    "{\"version\":\"v1\",\"requestId\":\"" + requestId + "\",\"ok\":false,\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"service is not allowed\"}}");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String readRequest(InputStream input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        while (true) {
            int read = input.read(buffer);
            if (read < 0) {
                return out.toString(java.nio.charset.StandardCharsets.UTF_8);
            }
            if (read == 0) {
                continue;
            }
            total += read;
            if (total > 64 * 1024) {
                throw new IllegalStateException("test request exceeds limit");
            }
            out.write(buffer, 0, read);
        }
    }

    private static void writeResponse(OutputStream output, String response) throws Exception {
        output.write(response.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        output.flush();
    }
}
