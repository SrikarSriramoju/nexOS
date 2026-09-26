package com.nexos.system;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentException;
import com.nexos.agent.AgentOperationsService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/system/power")
public class PowerController {
    private final AgentOperationsService agentOperations;
    private final ObjectMapper objectMapper;

    public PowerController(AgentOperationsService agentOperations, ObjectMapper objectMapper) {
        this.agentOperations = agentOperations;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/reboot")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> reboot() {
        return executeUnchecked(agentOperations::reboot);
    }

    @PostMapping("/shutdown")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> shutdown() {
        return executeUnchecked(agentOperations::shutdown);
    }

    private ResponseEntity<?> execute(JsonNode data) {
        if (data == null || !data.isObject()) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "invalid power operation response"));
        }
        return ResponseEntity.ok(objectMapper.convertValue(data, new TypeReference<Map<String, Object>>() {}));
    }

    private ResponseEntity<?> executeUnchecked(java.util.function.Supplier<JsonNode> operation) {
        try {
            return execute(operation.get());
        } catch (AgentException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.contains("[FORBIDDEN]")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", "agent refused the requested operation"));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "system power operation failed"));
        }
    }
}
