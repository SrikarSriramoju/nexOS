package com.nexos.config;

import com.nexos.system.MetricsWebSocketHandler;
import com.nexos.terminal.TerminalWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final MetricsWebSocketHandler metricsWebSocketHandler;
    private final TerminalWebSocketHandler terminalWebSocketHandler;

    public WebSocketConfig(MetricsWebSocketHandler metricsWebSocketHandler,
                           TerminalWebSocketHandler terminalWebSocketHandler) {
        this.metricsWebSocketHandler = metricsWebSocketHandler;
        this.terminalWebSocketHandler = terminalWebSocketHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(metricsWebSocketHandler, "/ws/metrics")
                .setAllowedOrigins("http://localhost:5173", "http://localhost:3000");

        registry.addHandler(terminalWebSocketHandler, "/ws/terminal")
                .setAllowedOrigins("http://localhost:5173", "http://localhost:3000");
    }
}