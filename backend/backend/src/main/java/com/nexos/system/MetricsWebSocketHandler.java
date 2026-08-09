package com.nexos.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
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
public class MetricsWebSocketHandler extends TextWebSocketHandler {

    private final SystemMetricsService metricsService;
    private final ObjectMapper objectMapper;
    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.debug("Metrics WebSocket connected: {}", session.getId());
        // Send initial metrics immediately
        sendMetrics(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.debug("Metrics WebSocket disconnected: {}, reason: {}", session.getId(), status.getReason());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // Optionally handle client messages (e.g., subscribe/unsubscribe)
        log.trace("Received metrics WS message: {}", message.getPayload());
    }

    @Scheduled(fixedRateString = "${nexos.metrics.interval-ms:1000}")
    public void broadcastMetrics() {
        if (sessions.isEmpty()) return;

        SystemMetrics metrics = metricsService.collectMetrics();
        String payload;
        try {
            payload = objectMapper.writeValueAsString(metrics);
        } catch (Exception e) {
            log.error("Failed to serialize metrics", e);
            return;
        }

        TextMessage message = new TextMessage(payload);
        for (WebSocketSession session : sessions) {
            if (session.isOpen()) {
                try {
                    session.sendMessage(message);
                } catch (IOException e) {
                    log.debug("Failed to send metrics to session {}: {}", session.getId(), e.getMessage());
                }
            }
        }
    }

    private void sendMetrics(WebSocketSession session) {
        if (!session.isOpen()) return;
        try {
            SystemMetrics metrics = metricsService.collectMetrics();
            String payload = objectMapper.writeValueAsString(metrics);
            session.sendMessage(new TextMessage(payload));
        } catch (Exception e) {
            log.debug("Failed to send initial metrics: {}", e.getMessage());
        }
    }
}