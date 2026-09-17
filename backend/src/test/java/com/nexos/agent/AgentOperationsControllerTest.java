package com.nexos.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.nexos.auth.User;
import org.springframework.security.web.method.annotation.AuthorizationDeniedException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOperationsControllerTest {
    @Mock
    AgentOperationsService agentOperations;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void successfulRestartReturnsAgentData() {
        AgentOperationsController controller = new AgentOperationsController(agentOperations);
        var data = mapper.createObjectNode().put("restarted", true);
        when(agentOperations.restartService(eq("nexos-agent-test.service"))).thenReturn(data);

        var response = controller.restartService("nexos-agent-test.service");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(data, response.getBody());
    }

    @Test
    void unavailableAgentReturnsBadGateway() {
        AgentOperationsController controller = new AgentOperationsController(agentOperations);
        when(agentOperations.restartService("nexos-agent-test.service"))
                .thenThrow(new AgentUnavailableException("nexos-agent is unavailable"));

        var response = controller.restartService("nexos-agent-test.service");

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "system operations temporarily unavailable"), response.getBody());
    }

    @Test
    void forbiddenAgentOperationReturnsForbidden() {
        AgentOperationsController controller = new AgentOperationsController(agentOperations);
        when(agentOperations.restartService("nexos-agent-test.service"))
                .thenThrow(new AgentException("agent error [FORBIDDEN]: service is not allowed"));

        var response = controller.restartService("nexos-agent-test.service");

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "agent refused the requested operation"), response.getBody());
    }

    @Test
    void otherAgentFailureReturnsBadGateway() {
        AgentOperationsController controller = new AgentOperationsController(agentOperations);
        when(agentOperations.restartService("nexos-agent-test.service"))
                .thenThrow(new AgentException("agent error [OPERATION_FAILED]: failed"));

        var response = controller.restartService("nexos-agent-test.service");

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "system operation failed"), response.getBody());
    }

    @Test
    void controllerRequiresPrivilegedRoleThroughMethodSecurity() throws Exception {
        var method = AgentOperationsController.class.getDeclaredMethod("restartService", String.class);
        var annotation = method.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
        assertNotNull(annotation);
        assertEquals("hasAnyRole('ADMIN','OPERATOR')", annotation.value());
    }
}
