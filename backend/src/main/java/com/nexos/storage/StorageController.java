package com.nexos.storage;

import com.fasterxml.jackson.databind.JsonNode;
import com.nexos.agent.AgentException;
import com.nexos.agent.AgentOperationsService;
import com.nexos.agent.AgentUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/storage")
public class StorageController {
    private final AgentOperationsService agentOperations;

    public StorageController(AgentOperationsService agentOperations) {
        this.agentOperations = agentOperations;
    }

    @PostMapping("/mount")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> mount(@RequestBody MountRequest request) {
        try {
            JsonNode data = agentOperations.mount(
                    request.device(),
                    request.mountName(),
                    request.filesystem());
            return ResponseEntity.ok(data);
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

    public record MountRequest(String device, String mountName, String filesystem) {}
}
