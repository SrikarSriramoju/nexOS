package com.nexos.system;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.agent.AgentException;
import com.nexos.agent.AgentOperationsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/system/network")
public class NetworkController {
    private final AgentOperationsService agentOperations;
    private final ObjectMapper objectMapper;

    public NetworkController(AgentOperationsService agentOperations, ObjectMapper objectMapper) {
        this.agentOperations = agentOperations;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/configure")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> configure(@Valid @RequestBody NetworkConfigureRequest request) {
        try {
            JsonNode data = agentOperations.configureNetwork(request.interfaceName(), request.method(), request.address(), request.gateway(), request.up());
            if (data == null || !data.isObject()) return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "invalid network response"));
            return ResponseEntity.ok(toResponseMap(data));
        } catch (AgentException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.contains("[FORBIDDEN]")) return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "agent refused the requested operation"));
            if (message.contains("[INVALID_REQUEST]") || message.contains("[INVALID_PAYLOAD]")) return ResponseEntity.badRequest().body(Map.of("error", "invalid network configuration request"));
            if (message.contains("[NOT_FOUND]")) return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "network interface was not found"));
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "network operation failed"));
        }
    }

    private Map<String, Object> toResponseMap(JsonNode data) {
        if (data == null || !data.isObject()) {
            throw new AgentException("agent returned invalid network response");
        }
        return objectMapper.convertValue(data, new TypeReference<Map<String, Object>>() {});
    }

    public record NetworkConfigureRequest(
            @NotBlank @Size(max = 15)
            @Pattern(regexp = "[A-Za-z0-9._-]+")
            String interfaceName,
            @NotBlank @Pattern(regexp = "manual|static|dhcp")
            String method,
            @Size(max = 64)
            String address,
            @Size(max = 64)
            String gateway,
            Boolean up) {}
}
