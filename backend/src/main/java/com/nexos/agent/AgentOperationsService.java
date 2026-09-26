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
        return agentClient.restartService(user.getUsername(), toAgentRole(user.getRole()), service);
    }

    public JsonNode unmount(String device, String mountName, String filesystem) {
        User user = authenticatedUser();
        return agentClient.unmount(user.getUsername(), toAgentRole(user.getRole()), device, mountName, filesystem);
    }

    public JsonNode reboot() {
        User user = authenticatedUser();
        return agentClient.reboot(user.getUsername(), toAgentRole(user.getRole()));
    }

    public JsonNode shutdown() {
        User user = authenticatedUser();
        return agentClient.shutdown(user.getUsername(), toAgentRole(user.getRole()));
    }

    public JsonNode configureNetwork(String interfaceName, String method, String address, String gateway, Boolean up) {
        User user = authenticatedUser();
        return agentClient.configureNetwork(user.getUsername(), toAgentRole(user.getRole()), interfaceName, method, address, gateway, up);
    }

    public JsonNode mount(String device, String mountName, String filesystem) {
        User user = authenticatedUser();
        return agentClient.mount(user.getUsername(), toAgentRole(user.getRole()), device, mountName, filesystem);
    }

    private static String toAgentRole(String applicationRole) {
        if (applicationRole == null) {
            throw new IllegalStateException("authenticated user role is required");
        }
        return switch (applicationRole.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "ADMIN" -> "Admin";
            case "OPERATOR" -> "Operator";
            case "VIEWER" -> "Viewer";
            default -> throw new IllegalStateException("unsupported authenticated user role");
        };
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
