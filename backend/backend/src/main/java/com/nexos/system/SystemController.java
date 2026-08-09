package com.nexos.system;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final SystemMetricsService metricsService;

    @GetMapping("/info")
    public ResponseEntity<?> getSystemInfo() {
        try {
            SystemInfo info = metricsService.getSystemInfo();
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity
                    .status(500)
                    .body(com.nexos.common.ApiError.of(500, "Internal Server Error", "Failed to get system info", "/api/system/info"));
        }
    }

    @GetMapping("/metrics")
    public ResponseEntity<?> getMetrics() {
        SystemMetrics metrics = metricsService.collectMetrics();
        return ResponseEntity.ok(metrics);
    }

    @GetMapping("/storage")
    public ResponseEntity<?> getStorage() {
        SystemMetrics metrics = metricsService.collectMetrics();
        return ResponseEntity.ok(metrics.getStorage());
    }

    @GetMapping("/network")
    public ResponseEntity<?> getNetwork() {
        SystemMetrics metrics = metricsService.collectMetrics();
        return ResponseEntity.ok(metrics.getNetwork());
    }
}