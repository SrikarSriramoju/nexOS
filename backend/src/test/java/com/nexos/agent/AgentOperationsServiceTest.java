package com.nexos.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.auth.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOperationsServiceTest {
    @Mock
    AgentClient agentClient;

    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void restartServiceUsesAuthenticatedUsernameAndStoredRole() {
        User user = User.of("alice", "hash");
        user.setRole("OPERATOR");
        authenticate(user);

        JsonNode expected = mapper.createObjectNode().put("restarted", true);
        when(agentClient.restartService("alice", "Operator", "nexos-agent-test.service"))
                .thenReturn(expected);

        AgentOperationsService service = new AgentOperationsService(agentClient);
        assertSame(expected, service.restartService("nexos-agent-test.service"));

        verify(agentClient).restartService(eq("alice"), eq("Operator"), eq("nexos-agent-test.service"));
    }

    @Test
    void mountUsesAuthenticatedUsernameAndStoredRole() {
        User user = User.of("alice", "hash");
        user.setRole("ADMIN");
        authenticate(user);

        JsonNode expected = mapper.createObjectNode().put("mounted", true);
        when(agentClient.mount("alice", "Admin", "/dev/disk/by-id/usb-test", "usb-test", "vfat"))
                .thenReturn(expected);

        AgentOperationsService service = new AgentOperationsService(agentClient);
        assertSame(expected, service.mount("/dev/disk/by-id/usb-test", "usb-test", "vfat"));

        verify(agentClient).mount("alice", "Admin", "/dev/disk/by-id/usb-test", "usb-test", "vfat");
    }

    @Test
    void suppliedHttpIdentityCannotBeInjectedBecauseServiceHasNoIdentityParameters() {
        User user = User.of("alice", "hash");
        user.setRole("OPERATOR");
        authenticate(user);

        when(agentClient.restartService("alice", "Operator", "nexos-agent-test.service"))
                .thenReturn(mapper.createObjectNode().put("restarted", true));

        AgentOperationsService service = new AgentOperationsService(agentClient);
        service.restartService("nexos-agent-test.service");

        verify(agentClient).restartService("alice", "Operator", "nexos-agent-test.service");
    }

    @Test
    void rejectsUnauthenticatedCaller() {
        SecurityContextHolder.clearContext();

        AgentOperationsService service = new AgentOperationsService(agentClient);
        assertThrows(IllegalStateException.class,
                () -> service.restartService("nexos-agent-test.service"));
    }

    @Test
    void rejectsNonUserPrincipal() {
        var authentication = new UsernamePasswordAuthenticationToken("alice", null);
        SecurityContextHolder.getContext().setAuthentication(authentication);

        AgentOperationsService service = new AgentOperationsService(agentClient);
        assertThrows(IllegalStateException.class,
                () -> service.restartService("nexos-agent-test.service"));
    }

    private static void authenticate(User user) {
        var authentication = new UsernamePasswordAuthenticationToken(user, null,
                java.util.List.of());
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
