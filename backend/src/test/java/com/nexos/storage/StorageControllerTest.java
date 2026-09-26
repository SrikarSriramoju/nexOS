package com.nexos.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentException;
import com.nexos.agent.AgentUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageControllerTest {
    @Mock
    StorageService storageService;

    private final ObjectMapper mapper = new ObjectMapper();

    private StorageController controller() {
        return new StorageController(storageService, mapper);
    }

    @Test
    void successfulMountReturnsAgentData() {
        StorageController controller = new StorageController(storageService);
        var data = mapper.createObjectNode().put("mounted", true);
        when(storageService.mount("/dev/disk/by-id/usb-test", "usb-test", "vfat")).thenReturn(data);

        var response = controller.mount(new StorageController.MountRequest(
                "/dev/disk/by-id/usb-test", "usb-test", "vfat"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(java.util.Map.of("mounted", true), response.getBody());
    }

    @Test
    void unavailableAgentReturnsBadGateway() {
        StorageController controller = new StorageController(storageService);
        when(storageService.mount("/dev/disk/by-id/usb-test", "usb-test", "vfat"))
                .thenThrow(new AgentUnavailableException("nexos-agent is unavailable"));

        var response = controller.mount(new StorageController.MountRequest(
                "/dev/disk/by-id/usb-test", "usb-test", "vfat"));

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "storage operations temporarily unavailable"), response.getBody());
    }

    @Test
    void forbiddenMountReturnsForbidden() {
        StorageController controller = new StorageController(storageService);
        when(storageService.mount("/dev/disk/by-id/usb-test", "usb-test", "vfat"))
                .thenThrow(new AgentException("agent error [FORBIDDEN]: mount is not allowed"));

        var response = controller.mount(new StorageController.MountRequest(
                "/dev/disk/by-id/usb-test", "usb-test", "vfat"));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "agent refused the requested operation"), response.getBody());
    }

    @Test
    void invalidMountRequestReturnsBadRequest() {
        StorageController controller = new StorageController(storageService);
        when(storageService.mount(eq("/dev/disk/by-id/usb-test"), eq("usb-test"), eq("vfat")))
                .thenThrow(new AgentException("agent error [INVALID_REQUEST]: invalid request"));

        var response = controller.mount(new StorageController.MountRequest(
                "/dev/disk/by-id/usb-test", "usb-test", "vfat"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(java.util.Map.of("error", "invalid mount request"), response.getBody());
    }

    @Test
    void successfulUnmountReturnsAgentData() {
        StorageController controller = new StorageController(storageService);
        var data = mapper.createObjectNode().put("mounted", false);
        when(storageService.unmount("/dev/disk/by-id/usb-test", "usb-test", "vfat")).thenReturn(data);
        var response = controller.unmount(new StorageController.MountRequest("/dev/disk/by-id/usb-test", "usb-test", "vfat"));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(java.util.Map.of("mounted", false), response.getBody());
    }

    @Test
    void controllerRequiresAdminRole() throws Exception {
        var method = StorageController.class.getDeclaredMethod("mount", StorageController.MountRequest.class);
        var annotation = method.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
        org.junit.jupiter.api.Assertions.assertNotNull(annotation);
        assertEquals("hasRole('ADMIN')", annotation.value());
    }
}

