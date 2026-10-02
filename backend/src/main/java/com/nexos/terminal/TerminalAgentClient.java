package com.nexos.terminal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class TerminalAgentClient {
    static final int MAX_FRAME_PAYLOAD = 64 * 1024;
    static final int FRAME_HEADER_SIZE = 5;
    static final byte FRAME_OPEN = 1;
    static final byte FRAME_INPUT = 2;
    static final byte FRAME_OUTPUT = 3;
    static final byte FRAME_RESIZE = 4;
    static final byte FRAME_CLOSE = 5;
    static final byte FRAME_ERROR = 6;

    private final ObjectMapper objectMapper;
    private final String socketPath;

    public TerminalAgentClient(
            ObjectMapper objectMapper,
            @Value("${nexos.terminal.agent-socket:/run/nexos-terminal.sock}") String socketPath) {
        this.objectMapper = objectMapper;
        this.socketPath = socketPath;
    }

    public TerminalConnection open(TerminalTicket ticket, int cols, int rows) throws IOException {
        SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            channel.connect(UnixDomainSocketAddress.of(socketPath));
            TerminalConnection connection = new TerminalConnection(channel);
            connection.open(ticket, cols, rows);
            return connection;
        } catch (Exception e) {
            try {
                channel.close();
            } catch (IOException ignored) {
            }
            if (e instanceof IOException io) {
                throw io;
            }
            throw new IOException("unable to open terminal agent session", e);
        }
    }

    public final class TerminalConnection implements Closeable {
        private final SocketChannel channel;
        private final InputStream input;
        private final OutputStream output;
        private final BufferedReader handshakeReader;
        private final BufferedWriter handshakeWriter;
        private final Object writeLock = new Object();
        private volatile boolean closed;

        private TerminalConnection(SocketChannel channel) throws IOException {
            this.channel = channel;
            this.input = Channels.newInputStream(channel);
            this.output = Channels.newOutputStream(channel);
            this.handshakeReader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            this.handshakeWriter = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        }

        private void open(TerminalTicket ticket, int cols, int rows) throws IOException {
            if (cols < 1 || cols > 200 || rows < 1 || rows > 100) {
                throw new IOException("invalid terminal size");
            }
            String role = switch (ticket.role().trim().toUpperCase(java.util.Locale.ROOT)) {
                case "ADMIN" -> "Admin";
                default -> throw new IOException("terminal access requires Admin role");
            };

            var request = objectMapper.createObjectNode();
            request.put("version", "v1");
            request.put("requestId", UUID.randomUUID().toString());
            request.put("userId", ticket.username());
            request.put("role", role);
            request.put("sourceIp", ticket.sourceIp());
            request.put("type", "open");
            request.put("cols", cols);
            request.put("rows", rows);

            synchronized (writeLock) {
                handshakeWriter.write(request.toString());
                handshakeWriter.newLine();
                handshakeWriter.flush();
            }

            String response = handshakeReader.readLine();
            if (response == null || response.length() > 65536) {
                throw new IOException("terminal agent did not return an open response");
            }
            JsonNode node = objectMapper.readTree(response);
            if (!"v1".equals(node.path("version").asText())
                    || !"open".equals(node.path("type").asText())
                    || node.path("sessionId").asText().isBlank()) {
                throw new IOException("invalid terminal agent open response");
            }
        }

        public Frame readFrame() throws IOException {
            byte[] header = input.readNBytes(FRAME_HEADER_SIZE);
            if (header.length == 0) {
                throw new IOException("terminal agent connection closed");
            }
            if (header.length != FRAME_HEADER_SIZE) {
                throw new IOException("truncated terminal frame header");
            }
            int kind = header[0] & 0xff;
            int length = ByteBuffer.wrap(header, 1, 4).order(ByteOrder.BIG_ENDIAN).getInt();
            if (kind == 0 || length < 0 || length > MAX_FRAME_PAYLOAD) {
                throw new IOException("invalid terminal frame");
            }
            byte[] payload = input.readNBytes(length);
            if (payload.length != length) {
                throw new IOException("truncated terminal frame payload");
            }
            return new Frame((byte) kind, payload);
        }

        public void writeFrame(byte kind, byte[] payload) throws IOException {
            if (payload == null) {
                payload = new byte[0];
            }
            if (kind == 0 || payload.length > MAX_FRAME_PAYLOAD) {
                throw new IOException("invalid terminal frame");
            }
            ByteBuffer header = ByteBuffer.allocate(FRAME_HEADER_SIZE).order(ByteOrder.BIG_ENDIAN);
            header.put(kind).putInt(payload.length).flip();
            synchronized (writeLock) {
                output.write(header.array());
                output.write(payload);
                output.flush();
            }
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                writeFrame(FRAME_CLOSE, objectMapper.createObjectNode()
                        .put("version", "v1")
                        .put("type", "close")
                        .toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
            try {
                channel.close();
            } catch (IOException ignored) {
            }
        }
    }

    public record Frame(byte kind, byte[] payload) {}
}
