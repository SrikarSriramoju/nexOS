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
    public ResponseEntity<?> unmount(@RequestBody MountRequest request) {
        try {
            JsonNode data = storageService.unmount(request.device(), request.mountName(), request.filesystem());
            return ResponseEntity.ok(toResponseMap(data));
        } catch (AgentUnavailableException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "storage operations temporarily unavailable"));
        } catch (AgentException e) {
            if (e.getMessage() != null && e.getMessage().contains("[FORBIDDEN]")) return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "agent refused the requested operation"));
            if (e.getMessage() != null && e.getMessage().contains("[INVALID_REQUEST]")) return ResponseEntity.badRequest().body(Map.of("error", "invalid unmount request"));
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "storage operation failed"));
        }
    }

    @PostMapping("/mount")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> mount(@RequestBody MountRequest request) {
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
            if (e.getMessage() != null && e.getMessage().contains("[FORBIDDEN]")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", "agent refused the requested operation"));
            }
            if (e.getMessage() != null && e.getMessage().contains("[INVALID_REQUEST]")) {
                return ResponseEntity.badRequest()
                        .body(Map.of("error", "invalid mount request"));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "storage operation failed"));
        }
    }

    private Map<String, Object> toResponseMap(JsonNode data) {
        if (data == null || !data.isObject()) {
            throw new AgentException("agent returned invalid storage response");
        }
        return objectMapper.convertValue(data, new TypeReference<Map<String, Object>>() {});
    }

    public record MountRequest(String device, String mountName, String filesystem) {}
}
