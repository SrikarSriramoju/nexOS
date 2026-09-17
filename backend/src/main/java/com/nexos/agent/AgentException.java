package com.nexos.agent;

/** Base exception for communication with the privileged nexos-agent. */
public class AgentException extends RuntimeException {
    public AgentException(String message) {
        super(message);
    }

    public AgentException(String message, Throwable cause) {
        super(message, cause);
    }
}
