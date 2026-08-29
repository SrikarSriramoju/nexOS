package com.nexos.system;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final SystemMetricsService metrics;

    public SystemController(SystemMetricsService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> body = new HashMap<>();
        body.put("hostname",      metrics.getHostname());
        body.put("kernel",        metrics.getKernelVersion());
        body.put("os",            System.getProperty("os.name"));
        body.put("arch",          System.getProperty("os.arch"));
        body.put("uptimeSeconds", metrics.getUptimeSeconds().orElse(0L));
        return body;
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> body = new HashMap<>();

        // CPU — a 0–1 fraction (frontend will multiply by 100 for percent)
        body.put("cpu", metrics.getCpuUsage().orElse(0.0));

        // Memory
        metrics.getMemoryMetrics().ifPresentOrElse(
            m -> {
                body.put("memoryUsedBytes",  m.usedBytes());
                body.put("memoryTotalBytes", m.totalBytes());
            },
            () -> {
                body.put("memoryUsedBytes",  0L);
                body.put("memoryTotalBytes", 0L);
            }
        );

        // Storage
        metrics.getStorageMetrics().ifPresentOrElse(
            s -> {
                body.put("storageUsedBytes",  s.usedBytes());
                body.put("storageTotalBytes", s.totalBytes());
            },
            () -> {
                body.put("storageUsedBytes",  0L);
                body.put("storageTotalBytes", 0L);
            }
        );

        // Network
        metrics.getNetworkMetrics().ifPresentOrElse(
            n -> {
                body.put("networkRxBytes", n.rxBytes());
                body.put("networkTxBytes", n.txBytes());
            },
            () -> {
                body.put("networkRxBytes", 0L);
                body.put("networkTxBytes", 0L);
            }
        );

        return body;
    }
}
