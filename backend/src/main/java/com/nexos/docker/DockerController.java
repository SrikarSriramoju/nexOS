package com.nexos.docker;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API for Docker container lifecycle operations.
 * All endpoints require authentication (enforced by SecurityConfig).
 */
@RestController
@RequestMapping("/api/docker")
public class DockerController {

    private final DockerService dockerService;

    public DockerController(DockerService dockerService) {
        this.dockerService = dockerService;
    }

    /**
     * Returns Docker Engine availability and a human-readable message.
     * Call this first — if Docker is unavailable, all other endpoints will
     * return a 502; this endpoint returns a 200 with the status so the
     * frontend can show an appropriate empty state.
     */
    @GetMapping("/status")
    public Map<String, Object> status() {
        if (dockerService.isAvailable()) {
            return Map.of(
                    "available", true,
                    "message", "Docker Engine is running"
            );
        }
        return Map.of(
                "available", false,
                "message", "Docker is not available. Ensure Docker is running and your user has access to /var/run/docker.sock (add user to the docker group)."
        );
    }

    /**
     * Lists all containers. By default shows only running containers.
     * Set ?all=true to include stopped/exited containers.
     */
    @GetMapping("/containers")
    public ResponseEntity<?> listContainers(@RequestParam(defaultValue = "false") boolean all) {
        if (!dockerService.isAvailable()) {
            return ResponseEntity
                    .status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of(
                            "error", "Docker is not available",
                            "available", false,
                            "message", "Ensure Docker is running and your user is in the docker group."
                    ));
        }
        List<ContainerDto> containers = dockerService.listContainers(all);
        return ResponseEntity.ok(containers);
    }

    /**
     * Starts a stopped container.
     */
    @PostMapping("/containers/{id}/start")
    public ResponseEntity<?> startContainer(@PathVariable String id) {
        if (!dockerService.isAvailable()) {
            return unavailable();
        }
        dockerService.startContainer(id);
        return ResponseEntity.ok(Map.of("id", id, "state", "started"));
    }

    /**
     * Stops a running container gracefully (SIGTERM, up to 10 seconds).
     */
    @PostMapping("/containers/{id}/stop")
    public ResponseEntity<?> stopContainer(@PathVariable String id) {
        if (!dockerService.isAvailable()) {
            return unavailable();
        }
        dockerService.stopContainer(id);
        return ResponseEntity.ok(Map.of("id", id, "state", "stopped"));
    }

    /**
     * Restarts a container (SIGTERM, wait, then SIGKILL after 10 seconds).
     */
    @PostMapping("/containers/{id}/restart")
    public ResponseEntity<?> restartContainer(@PathVariable String id) {
        if (!dockerService.isAvailable()) {
            return unavailable();
        }
        dockerService.restartContainer(id);
        return ResponseEntity.ok(Map.of("id", id, "state", "restarted"));
    }

    /**
     * Returns the last N log lines from a container. Default: 100 lines.
     */
    @GetMapping("/containers/{id}/logs")
    public ResponseEntity<?> getContainerLogs(
            @PathVariable String id,
            @RequestParam(defaultValue = "100") int tail
    ) {
        if (!dockerService.isAvailable()) {
            return unavailable();
        }
        String logs = dockerService.getContainerLogs(id, tail);
        return ResponseEntity.ok(Map.of(
                "id", id,
                "tail", tail,
                "logs", logs
        ));
    }

    private ResponseEntity<Map<String, String>> unavailable() {
        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of(
                        "error", "Docker is not available",
                        "available", "false",
                        "message", "Ensure Docker is running and your user is in the docker group."
                ));
    }
}
