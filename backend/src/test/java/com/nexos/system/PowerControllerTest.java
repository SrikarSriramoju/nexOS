package com.nexos.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentOperationsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PowerControllerTest {
    @Mock
    AgentOperationsService agentOperations;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void rebootReturnsAgentData() {
        when(agentOperations.reboot()).thenReturn(
                mapper.createObjectNode().put("operation", "reboot").put("accepted", true));

        var response = new PowerController(agentOperations, mapper).reboot();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(java.util.Map.of("operation", "reboot", "accepted", true),
                mapper.convertValue(response.getBody(), java.util.Map.class));
    }

    @Test
    void shutdownReturnsAgentData() {
        when(agentOperations.shutdown()).thenReturn(
                mapper.createObjectNode().put("operation", "poweroff").put("accepted", true));

        var response = new PowerController(agentOperations, mapper).shutdown();

        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void endpointsRequireAdminRole() throws Exception {
        var reboot = PowerController.class.getDeclaredMethod("reboot");
        var shutdown = PowerController.class.getDeclaredMethod("shutdown");
        var annotation = reboot.getAnnotation(
                org.springframework.security.access.prepost.PreAuthorize.class);
        var shutdownAnnotation = shutdown.getAnnotation(
                org.springframework.security.access.prepost.PreAuthorize.class);

        org.junit.jupiter.api.Assertions.assertNotNull(annotation);
        org.junit.jupiter.api.Assertions.assertNotNull(shutdownAnnotation);
        assertEquals("hasRole('ADMIN')", annotation.value());
        assertEquals("hasRole('ADMIN')", shutdownAnnotation.value());
    }
}
