package com.nexos.terminal;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class TerminalWebSocketConfig implements WebSocketConfigurer {
    private final TerminalTicketService ticketService;
    private final TerminalAgentClient agentClient;
    private final ObjectMapper objectMapper;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new TerminalWebSocketHandler(ticketService, agentClient, objectMapper), "/ws/terminal")
                .addInterceptors(new TerminalTicketHandshakeInterceptor())
                .setAllowedOriginPatterns("http://localhost:5173", "http://localhost:3000");
    }
}
