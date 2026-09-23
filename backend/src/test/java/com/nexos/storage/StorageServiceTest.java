package com.nexos.storage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentOperationsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageServiceTest {
    @Mock
    AgentOperationsService agentOperations;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void mountDelegatesToAgentOperations() {
        JsonNode expected = mapper.createObjectNode().put("mounted", true);
        when(agentOperations.mount("/dev/disk/by-id/usb-test", "usb-test", "vfat"))
                .thenReturn(expected);

        StorageService service = new StorageService(agentOperations);

        assertSame(expected, service.mount(
                "/dev/disk/by-id/usb-test", "usb-test", "vfat"));
        verify(agentOperations).mount(
                "/dev/disk/by-id/usb-test", "usb-test", "vfat");
    }
}
