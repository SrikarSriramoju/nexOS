package com.nexos.agent;

/** Raised when the local privileged agent cannot be reached or does not respond in time. */
public class AgentUnavailableException extends AgentException {
    public AgentUnavailableException(String message) {
        super(message);
    }

    public AgentUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
