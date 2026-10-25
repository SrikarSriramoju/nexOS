package com.nexos.terminal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.audit.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TerminalWebSocketHandlerTest {

    @Test
    void websocketSendsAreSerializedAcrossMetadataAndOutputPumps() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        WebSocketMessage<?> message = mock(WebSocketMessage.class);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        doAnswer(invocation -> {
            int current = active.incrementAndGet();
            maximum.accumulateAndGet(current, Math::max);
            Thread.sleep(3);
            active.decrementAndGet();
            return null;
        }).when(session).sendMessage(any());

        int count = 16;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(count);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                TerminalWebSocketHandler.sendSynchronized(session, message);
                return null;
            }));
        }
        start.countDown();
        for (var future : futures) {
            future.get();
        }
        executor.shutdownNow();

        assertEquals(1, maximum.get());
        verify(session, times(count)).sendMessage(message);
    }

    @Test
    void fourActiveSessionsAreAdmittedAndFifthIsRejected() throws Exception {
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), mock(AuditLogService.class));
        handler.setAgentConnector(bridge -> bridge.setSessionId(UUID.randomUUID().toString()));

        List<WebSocketSession> sessions = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            WebSocketSession s = mockSession(1L, "127.0.0.1", null);
            sessions.add(s);
            handler.afterConnectionEstablished(s);
        }

        assertEquals(4, handler.getUserSessionCount(1L));
        assertEquals(4, handler.getActiveSessionCount());
        for (WebSocketSession s : sessions) {
            verify(s, never()).close(any());
        }

        // 5th session attempt must be rejected with POLICY_VIOLATION
        WebSocketSession s5 = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(s5);

        verify(s5).close(CloseStatus.POLICY_VIOLATION);
        assertEquals(4, handler.getUserSessionCount(1L));
        assertEquals(4, handler.getActiveSessionCount());
    }

    @Test
    void simultaneousAttemptsAtTheLimitEnforceQuotaAtomically() throws Exception {
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), mock(AuditLogService.class));
        handler.setAgentConnector(bridge -> {
            try {
                Thread.sleep(5); // Simulate brief I/O during agent connection
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            bridge.setSessionId(UUID.randomUUID().toString());
        });

        int totalAttempts = 20;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(totalAttempts);
        List<WebSocketSession> sessions = new ArrayList<>();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < totalAttempts; i++) {
            WebSocketSession s = mockSession(1L, "127.0.0.1", null);
            sessions.add(s);
            futures.add(executor.submit(() -> {
                start.await();
                handler.afterConnectionEstablished(s);
                return null;
            }));
        }

        start.countDown();
        for (var future : futures) {
            future.get();
        }
        executor.shutdownNow();

        assertEquals(4, handler.getUserSessionCount(1L));
        assertEquals(4, handler.getActiveSessionCount());

        int admitted = 0;
        int rejected = 0;
        for (WebSocketSession s : sessions) {
            try {
                verify(s, times(1)).close(CloseStatus.POLICY_VIOLATION);
                rejected++;
            } catch (AssertionError e) {
                admitted++;
            }
        }

        assertEquals(4, admitted);
        assertEquals(16, rejected);
    }

    @Test
    void closingSessionReleasesQuotaForNewSession() throws Exception {
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), mock(AuditLogService.class));
        List<String> sessionIds = new ArrayList<>();
        handler.setAgentConnector(bridge -> {
            String sid = UUID.randomUUID().toString();
            sessionIds.add(sid);
            bridge.setSessionId(sid);
        });

        for (int i = 0; i < 4; i++) {
            WebSocketSession s = mockSession(1L, "127.0.0.1", null);
            handler.afterConnectionEstablished(s);
        }

        assertEquals(4, handler.getUserSessionCount(1L));
        assertEquals(4, handler.getActiveSessionCount());

        // Close one session
        String toClose = sessionIds.get(0);
        TerminalWebSocketHandler.SessionBridge bridge = handler.getActiveSession(toClose);
        bridge.closeNow("client_close");

        assertEquals(3, handler.getUserSessionCount(1L));
        assertEquals(3, handler.getActiveSessionCount());

        // 5th session can now be admitted
        WebSocketSession s5 = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(s5);

        verify(s5, never()).close(any());
        assertEquals(4, handler.getUserSessionCount(1L));
        assertEquals(4, handler.getActiveSessionCount());
    }

    @Test
    void setupFailureBeforeSessionIdAssignmentReleasesQuota() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        handler.setAgentConnector(bridge -> {
            throw new IOException("Agent Unix socket offline");
        });

        WebSocketSession s = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(s);

        verify(s).close(CloseStatus.SERVER_ERROR);
        assertEquals(0, handler.getUserSessionCount(1L));
        assertEquals(0, handler.getActiveSessionCount());
        verify(audit, never()).record(any(), any(), any(), any(), any(), any());
    }

    @Test
    void setupFailureAfterSessionIdAssignmentReleasesQuota() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        String assignedId = "session-" + UUID.randomUUID();
        handler.setAgentConnector(bridge -> bridge.setSessionId(assignedId));

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        doThrow(new IOException("client disconnected during handshake metadata"))
                .when(session).sendMessage(any());

        handler.afterConnectionEstablished(session);

        verify(session).close(CloseStatus.SERVER_ERROR);
        assertEquals(0, handler.getUserSessionCount(1L));
        assertEquals(0, handler.getActiveSessionCount());
        verify(audit, never()).record(any(), any(), any(), any(), any(), any());
    }

    @Test
    void repeatedCleanupDoesNotDecrementQuotaMoreThanOnce() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        String sid = "session-123";
        handler.setAgentConnector(bridge -> bridge.setSessionId(sid));

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(session);

        assertEquals(1, handler.getUserSessionCount(1L));
        assertEquals(1, handler.getActiveSessionCount());

        TerminalWebSocketHandler.SessionBridge bridge = handler.getActiveSession(sid);
        // First cleanup
        bridge.closeNow("client_close");
        assertEquals(0, handler.getUserSessionCount(1L));
        assertEquals(0, handler.getActiveSessionCount());

        // Repeated cleanups must be idempotent
        bridge.closeNow("client_close");
        bridge.releaseQuotaOnce();
        bridge.abortSetup(CloseStatus.SERVER_ERROR);

        assertEquals(0, handler.getUserSessionCount(1L));
        assertEquals(0, handler.getActiveSessionCount());

        // terminal.open once and terminal.close once
        verify(audit, times(1)).record(eq(1L), any(), eq("terminal.open"), eq(sid), eq("success"), any());
        verify(audit, times(1)).record(eq(1L), any(), eq("terminal.close"), eq(sid), eq("success"), any());
        verifyNoMoreInteractions(audit);
    }

    @Test
    void failedSetupDoesNotPreventLaterConnectionFromBeingAdmitted() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        handler.setAgentConnector(bridge -> {
            throw new IOException("Agent Unix socket offline");
        });

        WebSocketSession failedSession = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(failedSession);

        verify(failedSession).close(CloseStatus.SERVER_ERROR);
        assertEquals(0, handler.getUserSessionCount(1L));
        assertEquals(0, handler.getActiveSessionCount());

        // Subsequent session with healthy connector succeeds
        String healthyId = "session-healthy-456";
        handler.setAgentConnector(bridge -> bridge.setSessionId(healthyId));
        WebSocketSession successSession = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(successSession);

        verify(successSession, never()).close(any());
        assertEquals(1, handler.getUserSessionCount(1L));
        assertEquals(1, handler.getActiveSessionCount());
        verify(audit, times(1)).record(eq(1L), any(), eq("terminal.open"), eq(healthyId), eq("success"), any());
    }

    @Test
    void resumeSessionPreservesQuota() throws Exception {
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), mock(AuditLogService.class));
        String fixedSessionId = "session-fixed-123";
        handler.setAgentConnector(bridge -> bridge.setSessionId(fixedSessionId));

        WebSocketSession s1 = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(s1);

        assertEquals(1, handler.getUserSessionCount(1L));

        // Detach session
        handler.afterConnectionClosed(s1, CloseStatus.NORMAL);
        assertEquals(1, handler.getUserSessionCount(1L));

        // Resume with matching session id
        WebSocketSession sResume = mockSession(1L, "127.0.0.1", fixedSessionId);
        handler.afterConnectionEstablished(sResume);

        verify(sResume, never()).close(any());
        assertEquals(1, handler.getUserSessionCount(1L));
        assertEquals(1, handler.getActiveSessionCount());
    }

    @Test
    void shutdownWhileAgentConnectionSetupIsBlockedReleasesQuotaAndAborts() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);

        CountDownLatch inSetup = new CountDownLatch(1);
        CountDownLatch unblockSetup = new CountDownLatch(1);

        handler.setAgentConnector(bridge -> {
            bridge.setSessionId("session-blocked-shutdown");
            inSetup.countDown();
            try {
                unblockSetup.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted during connect", e);
            }
        });

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> setupFuture = executor.submit(() -> handler.afterConnectionEstablished(session));

        assertTrue(inSetup.await(5, TimeUnit.SECONDS));
        assertEquals(1, handler.getUserSessionCount(1L));

        // Trigger shutdown while setup is blocked
        handler.closeAll();

        // Now unblock setup
        unblockSetup.countDown();
        setupFuture.get(5, TimeUnit.SECONDS);
        executor.shutdownNow();

        // Active sessions must be 0, quota must be 0, no audit open/close emitted
        assertEquals(0, handler.getActiveSessionCount());
        assertEquals(0, handler.getUserSessionCount(1L));
        verify(audit, never()).record(any(), any(), any(), any(), any(), any());
        verify(session).close(CloseStatus.SERVICE_RESTARTED);
    }

    @Test
    void shutdownImmediatelyAfterRegistrationAbortsSetupWithoutAuditOrPumping() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        String sid = "session-reg-race";
        handler.setAgentConnector(bridge -> bridge.setSessionId(sid));

        // When registered in active map, trigger handler.closeAll() immediately
        handler.setRegistrationHook(bridge -> handler.closeAll());

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(session);

        assertEquals(0, handler.getActiveSessionCount());
        assertEquals(0, handler.getUserSessionCount(1L));
        assertNull(handler.getActiveSession(sid));
        verify(audit, never()).record(any(), any(), eq("terminal.open"), any(), any(), any());
        verify(audit, never()).record(any(), any(), eq("terminal.close"), any(), any(), any());
        verify(session).close(CloseStatus.SERVICE_RESTARTED);
    }

    @Test
    void bridgeClosedImmediatelyAfterRegistrationCannotEmitTerminalOpenOrStartPumping() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        String sid = "session-closed-race";
        handler.setAgentConnector(bridge -> bridge.setSessionId(sid));

        // When registered, simulate client close or disconnect before setup completes
        handler.setRegistrationHook(bridge -> bridge.closeNow("client_close"));

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(session);

        assertEquals(0, handler.getActiveSessionCount());
        assertEquals(0, handler.getUserSessionCount(1L));
        assertNull(handler.getActiveSession(sid));
        // Verify terminal.open was NEVER recorded
        verify(audit, never()).record(any(), any(), eq("terminal.open"), any(), any(), any());
        // Verify terminal.close was NEVER recorded because session never opened
        verify(audit, never()).record(any(), any(), eq("terminal.close"), any(), any(), any());
    }

    @Test
    void jvmErrorDuringSetupCleansUpQuotaAndRethrows() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        CustomSetupError customError = new CustomSetupError("Fatal JVM error during setup");

        handler.setAgentConnector(bridge -> {
            bridge.setSessionId("session-error");
            throw customError;
        });

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        CustomSetupError thrown = assertThrows(CustomSetupError.class, () -> handler.afterConnectionEstablished(session));
        assertSame(customError, thrown);

        assertEquals(0, handler.getActiveSessionCount());
        assertEquals(0, handler.getUserSessionCount(1L));
        verify(session).close(CloseStatus.SERVER_ERROR);
        verify(audit, never()).record(any(), any(), any(), any(), any(), any());
    }

    @Test
    void connectionAttemptDuringShutdownIsRejectedWithoutAcquiringQuota() throws Exception {
        AuditLogService audit = mock(AuditLogService.class);
        TerminalWebSocketHandler handler = new TerminalWebSocketHandler(new ObjectMapper(), audit);
        handler.closeAll();

        WebSocketSession session = mockSession(1L, "127.0.0.1", null);
        handler.afterConnectionEstablished(session);

        assertEquals(0, handler.getUserSessionCount(1L));
        assertEquals(0, handler.getActiveSessionCount());
        verify(session).close(CloseStatus.SERVICE_RESTARTED);
        verify(audit, never()).record(any(), any(), any(), any(), any(), any());
    }

    private static class CustomSetupError extends Error {
        CustomSetupError(String message) {
            super(message);
        }
    }

    private WebSocketSession mockSession(Long userId, String sourceIp, String resumeSessionId) {
        WebSocketSession session = mock(WebSocketSession.class);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(TerminalWebSocketHandler.TICKET_ATTRIBUTE, new TerminalTicketService.Ticket(
                userId,
                "admin",
                "ADMIN",
                resumeSessionId,
                sourceIp,
                Instant.now().plusSeconds(60)
        ));
        when(session.getAttributes()).thenReturn(attributes);
        when(session.isOpen()).thenReturn(true);
        when(session.getRemoteAddress()).thenReturn(new InetSocketAddress(sourceIp, 54321));
        return session;
    }
}
