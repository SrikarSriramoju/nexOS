package com.nexos.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentException;
import com.nexos.agent.AgentOperationsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NetworkControllerTest {
    @Mock
    AgentOperationsService agentOperations;

    private final ObjectMapper mapper = new ObjectMapper();

    private NetworkController controller() {
        return new NetworkController(agentOperations, mapper);
    }

    @Test
    void successfulConfigureReturnsAgentData() {
        var data = mapper.createObjectNode()
                .put("interface", "eth0")
                .put("method", "static")
                .put("configured", true);
        when(agentOperations.configureNetwork(
                "eth0", "static", "192.168.1.20/24", "192.168.1.1", true))
                .thenReturn(data);

        var response = controller().configure(new NetworkController.NetworkConfigureRequest(
                "eth0", "static", "192.168.1.20/24", "192.168.1.1", true));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(java.util.Map.of(
                "interface", "eth0",
                "method", "static",
                "configured", true), response.getBody());
    }

    @Test
    void forbiddenConfigureReturnsForbidden() {
        when(agentOperations.configureNetwork("eth0", "manual", null, null, false))
                .thenThrow(new AgentException("agent error [FORBIDDEN]: network operation is not allowed"));

        var response = controller().configure(new NetworkController.NetworkConfigureRequest(
                "eth0", "manual", null, null, false));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "agent refused the requested operation"), response.getBody());
    }

    @Test
    void controllerRequiresAdminRole() throws Exception {
        var method = NetworkController.class.getDeclaredMethod(
                "configure", NetworkController.NetworkConfigureRequest.class);
        var annotation = method.getAnnotation(
                org.springframework.security.access.prepost.PreAuthorize.class);
        org.junit.jupiter.api.Assertions.assertNotNull(annotation);
        assertEquals("hasRole('ADMIN')", annotation.value());
    }
}
