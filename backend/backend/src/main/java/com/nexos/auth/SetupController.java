package com.nexos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/setup")
@RequiredArgsConstructor
public class SetupController {

    private final SetupService setupService;

    @GetMapping("/status")
    public ResponseEntity<?> status() {
        SetupStatus status = setupService.getStatus();
        return ResponseEntity.ok(new SetupStatusResponse(status.isInitialized(), status.getServerName(), status.getFilesystemRoot()));
    }

    @PostMapping("/initialize")
    public ResponseEntity<?> initialize(@RequestBody InitializeRequest request) {
        if (request.serverName() == null || request.serverName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Server name is required"));
        }
        if (request.username() == null || request.username().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Username is required"));
        }
        if (request.password() == null || request.password().length() < 8) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must be at least 8 characters"));
        }

        String filesystemRoot = request.filesystemRoot() != null ? request.filesystemRoot() : "/DATA";

        try {
            SetupStatus status = setupService.initialize(
                    request.serverName().trim(),
                    request.username().trim(),
                    request.password(),
                    filesystemRoot
            );
            return ResponseEntity.ok(new SetupStatusResponse(status.isInitialized(), status.getServerName(), status.getFilesystemRoot()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    public record InitializeRequest(String serverName, String username, String password, String filesystemRoot) {}
    public record SetupStatusResponse(boolean initialized, String serverName, String filesystemRoot) {}
}