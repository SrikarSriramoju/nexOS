package com.nexos.terminal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TerminalAuditOutcomeTest {

    @Test
    void normalClosuresAreSuccessful() {
        assertEquals("success",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("shell_exit"));
        assertEquals("success",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("client_close"));
    }

    @Test
    void expirationAndShutdownAreInterrupted() {
        assertEquals("interrupted",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("expired"));
        assertEquals("interrupted",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("server_shutdown"));
    }

    @Test
    void failuresAreNotReportedAsSuccessful() {
        assertEquals("failed",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("write_failed"));
        assertEquals("failed",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("text_frames_not_allowed"));
        assertEquals("failed",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("resume_failed"));
        assertEquals("failed",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("agent_disconnect"));
        assertEquals("failed",
                TerminalWebSocketHandler.auditOutcomeForCloseReason("unexpected_reason"));
    }
}
