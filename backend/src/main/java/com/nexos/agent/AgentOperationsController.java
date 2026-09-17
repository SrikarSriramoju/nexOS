package com.nexos.agent;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/system/services")
public class AgentOperationsController {
    private final AgentOperationsService agentOperations;

    public AgentOperationsController(AgentOperationsService agentOperations) {
        this.agentOperations = agentOperations;
    }

    @PostMapping("/{service}/restart")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public ResponseEntity<?> restartService(@PathVariable String service) {
        try {
            JsonNode data = agentOperations.restartService(service);
            return ResponseEntity.ok(data);
        } catch (AgentUnavailableException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "system operations temporarily unavailable"));
        } catch (AgentException e) {
            if (e.getMessage() != null && e.getMessage().contains("[FORBIDDEN]")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", "agent refused the requested operation"));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "system operation failed"));
        }
    }
}
