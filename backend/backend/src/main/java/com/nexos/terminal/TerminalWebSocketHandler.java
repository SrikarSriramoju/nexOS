package com.nexos.terminal;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
@Slf4j
public class TerminalWebSocketHandler extends TextWebSocketHandler {

    private final ObjectMapper objectMapper;
    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info("Terminal WebSocket connected: {}", session.getId());

        try {
            String welcome = objectMapper.writeValueAsString(
                new TerminalMessage("data", "\r\n[32mWelcome to NexOS Terminal (V0.1 Placeholder)[0m\r\n")
            );
            session.sendMessage(new TextMessage(welcome));

            String help = objectMapper.writeValueAsString(
                new TerminalMessage("data", "[90mThis is a V0.1 placeholder. Full PTY implementation requires the nexos-agent (Go binary).[0m\r\n")
            );
            session.sendMessage(new TextMessage(help));

            String prompt = objectMapper.writeValueAsString(
                new TerminalMessage("data", "[90mType 'help' for available commands.[0m\r\n$ ")
            );
            session.sendMessage(new TextMessage(prompt));
        } catch (IOException e) {
            log.error("Failed to send welcome message", e);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("Terminal WebSocket disconnected: {}, reason: {}", session.getId(), status.getReason());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        try {
            TerminalMessage msg = objectMapper.readValue(message.getPayload(), TerminalMessage.class);

            if ("data".equals(msg.type())) {
                // Echo back for demo (in real implementation, this goes to PTY)
                String response = processCommand(msg.data());
                String reply = objectMapper.writeValueAsString(new TerminalMessage("data", response));
                session.sendMessage(new TextMessage(reply));
            } else if ("resize".equals(msg.type())) {
                // Handle terminal resize - in real implementation, resize PTY
                log.debug("Terminal resize requested: {}x{}", msg.cols(), msg.rows());
            }
        } catch (Exception e) {
            log.error("Failed to handle terminal message", e);
            try {
                String error = objectMapper.writeValueAsString(
                    new TerminalMessage("error", "Internal error: " + e.getMessage())
                );
                session.sendMessage(new TextMessage(error));
            } catch (IOException ex) {
                // ignore
            }
        }
    }

    private String processCommand(String input) {
        String cmd = input.trim();
        if (cmd.isEmpty()) {
            return "$ ";
        }

        String output;
        String[] parts = cmd.split("\\s+");
        String command = parts[0].toLowerCase();

        switch (command) {
            case "help":
                output = "Available commands:\r\n  help     - Show this help\r\n  clear    - Clear terminal\r\n  echo     - Echo arguments\r\n  date     - Show current date\r\n  whoami   - Show current user\r\n  pwd      - Show current directory\r\n  ls       - List directory contents\r\n  exit     - Disconnect from terminal";
                break;
            case "clear":
                output = "[2J[H";
                break;
            case "date":
                output = java.time.LocalDateTime.now().toString();
                break;
            case "whoami":
                output = "nexos-user";
                break;
            case "echo":
                output = cmd.length() > 5 ? cmd.substring(5) : "";
                break;
            case "pwd":
                output = "/home/nexos-user";
                break;
            case "ls":
                output = "Desktop  Documents  Downloads  Music  Pictures  Videos";
                break;
            case "exit":
                output = "\r\n[33mDisconnecting...[0m\r\n";
                break;
            default:
                output = "[31mCommand not found: " + command + "[0m";
        }

        return output + "\r\n$ ";
    }

    public record TerminalMessage(
            String type,  // "data", "resize", "error"
            String data,
            Integer cols,
            Integer rows
    ) {
        public TerminalMessage(String type, String data) {
            this(type, data, null, null);
        }
    }
}