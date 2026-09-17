package com.nexos.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.nexos.auth.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Backend service boundary for privileged operations. Identity and role are
 * always derived from the authenticated Spring Security principal; callers
 * cannot supply them as operation parameters.
 */
@Service
public class AgentOperationsService {
    private final AgentClient agentClient;

    public AgentOperationsService(AgentClient agentClient) {
        this.agentClient = agentClient;
    }

    public JsonNode restartService(String service) {
        User user = authenticatedUser();
        return agentClient.restartService(user.getUsername(), user.getRole(), service);
    }

    private static User authenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new IllegalStateException("authenticated user is required");
        }
        Object principal = authentication.getPrincipal();
        if (!(principal instanceof User user)) {
            throw new IllegalStateException("authenticated NexOS user is required");
        }
        return user;
    }
}
