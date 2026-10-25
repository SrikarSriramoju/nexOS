package com.nexos.storage;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentException;
import com.nexos.agent.AgentUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

@RestController
@RequestMapping("/api/storage")
public class StorageController {
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    public StorageController(StorageService storageService, ObjectMapper objectMapper) {
        this.storageService = storageService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/unmount")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> unmount(@Valid @RequestBody MountRequest request) {
        try {
            JsonNode data = storageService.unmount(request.device(), request.mountName(), request.filesystem());
            return ResponseEntity.ok(toResponseMap(data));
        } catch (AgentUnavailableException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "storage operations temporarily unavailable"));
        } catch (AgentException e) {
            return agentErrorResponse(e, "invalid unmount request");
        }
    }

    @PostMapping("/mount")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> mount(@Valid @RequestBody MountRequest request) {
        try {
            JsonNode data = storageService.mount(
                    request.device(),
                    request.mountName(),
                    request.filesystem());
            return ResponseEntity.ok(toResponseMap(data));
        } catch (AgentUnavailableException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "storage operations temporarily unavailable"));
        } catch (AgentException e) {
            return agentErrorResponse(e, "invalid mount request");
        }
    }

    private ResponseEntity<Map<String, String>> agentErrorResponse(AgentException exception, String invalidRequestMessage) {
        String message = exception.getMessage() == null ? "" : exception.getMessage();
        if (message.contains("[FORBIDDEN]")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "agent refused the requested operation"));
        }
        if (message.contains("[UNAUTHORIZED]")) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "agent refused the requested operation"));
        }
        if (message.contains("[INVALID_REQUEST]") || message.contains("[INVALID_PAYLOAD]")) {
            return ResponseEntity.badRequest().body(Map.of("error", invalidRequestMessage));
        }
        if (message.contains("[NOT_FOUND]")) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "requested storage resource was not found"));
        }
        if (message.contains("[CONFLICT]")) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "storage operation conflicts with the current state"));
        }
        if (message.contains("[TIMEOUT]")) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                    .body(Map.of("error", "storage operation timed out"));
        }
        if (message.contains("[AUDIT_FAILURE]")) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "storage operation completed but could not be durably audited"));
        }
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "storage operation failed"));
    }

    private Map<String, Object> toResponseMap(JsonNode data) {
        if (data == null || !data.isObject()) {
            throw new AgentException("agent returned invalid storage response");
        }
        return objectMapper.convertValue(data, new TypeReference<Map<String, Object>>() {});
    }

    public record MountRequest(
            @NotBlank @Size(max = 256)
            @Pattern(regexp = "/dev/disk/by-id/usb-[^\\x00-\\x1F\\x7F]{1,240}") String device,
            @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String mountName,
            @NotBlank @Pattern(regexp = "ext4|vfat|exfat|ntfs3") String filesystem) {}
}
