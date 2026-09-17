package com.nexos.system;

import com.nexos.files.FileService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemController {
    private final SystemMetricsService metrics;
    private final FileService fileService;
    private final NetworkInterfaceService networkInterfaces;
    private final GpuMetricsService gpuMetrics;
    private final ThermalMetricsService thermalMetrics;

    public SystemController(SystemMetricsService metrics, FileService fileService, NetworkInterfaceService networkInterfaces,
                            GpuMetricsService gpuMetrics, ThermalMetricsService thermalMetrics) {
        this.metrics = metrics;
        this.fileService = fileService;
        this.networkInterfaces = networkInterfaces;
        this.gpuMetrics = gpuMetrics;
        this.thermalMetrics = thermalMetrics;
    }

    @GetMapping("/info")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR','VIEWER')")
    public Map<String, Object> info() {
        Map<String, Object> body = new HashMap<>();
        body.put("hostname", metrics.getHostname());
        body.put("kernel", metrics.getKernelVersion());
        body.put("os", System.getProperty("os.name"));
        body.put("arch", System.getProperty("os.arch"));
        body.put("uptimeSeconds", metrics.getUptimeSeconds().orElse(0L));
        return body;
    }

    @GetMapping("/stats")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR','VIEWER')")
    public Map<String, Object> stats() {
        Map<String, Object> body = new HashMap<>();
        body.put("cpu", metrics.getCpuUsage().orElse(0.0));
        metrics.getMemoryMetrics().ifPresentOrElse(
            m -> { body.put("memoryUsedBytes", m.usedBytes()); body.put("memoryTotalBytes", m.totalBytes()); },
            () -> { body.put("memoryUsedBytes", 0L); body.put("memoryTotalBytes", 0L); }
        );
        metrics.getStorageMetrics().ifPresentOrElse(
            s -> { body.put("storageUsedBytes", s.usedBytes()); body.put("storageTotalBytes", s.totalBytes()); },
            () -> { body.put("storageUsedBytes", 0L); body.put("storageTotalBytes", 0L); }
        );
        metrics.getNetworkMetrics().ifPresentOrElse(
            n -> { body.put("networkRxBytes", n.rxBytes()); body.put("networkTxBytes", n.txBytes()); },
            () -> { body.put("networkRxBytes", 0L); body.put("networkTxBytes", 0L); }
        );
        return body;
    }

    @GetMapping("/hardware")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR','VIEWER')")
    public Map<String, Object> hardware() {
        Map<String, Object> body = new HashMap<>();
        body.put("gpus", gpuMetrics.getGpuMetrics());
        body.put("cpuTemperatures", thermalMetrics.getCpuTemperatures());
        body.put("systemPower", gpuMetrics.getSystemPower());
        return body;
    }

    @GetMapping("/storage")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR','VIEWER')")
    public Map<String, Long> storage() {
        FileService.StorageStats stats = fileService.storageStats();
        long total = stats.totalBytes();
        long used = stats.usedBytes();
        long free = total >= 0 && used >= 0 ? Math.max(0L, total - used) : -1L;
        return Map.of("totalBytes", total, "usedBytes", used, "freeBytes", free);
    }

    @GetMapping("/network/interfaces")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR','VIEWER')")
    public java.util.List<NetworkInterfaceService.NetworkInterfaceInfo> networkInterfaces() {
        return networkInterfaces.getInterfaces();
    }
}
