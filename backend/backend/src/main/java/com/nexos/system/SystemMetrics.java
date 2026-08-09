package com.nexos.system;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SystemMetrics {
    private long timestamp;
    private CpuMetrics cpu = new CpuMetrics();
    private MemoryMetrics memory = new MemoryMetrics();
    private StorageMetrics storage = new StorageMetrics();
    private NetworkMetrics network = new NetworkMetrics();
    private SystemMetrics2 system = new SystemMetrics2();

    @Getter @Setter
    public static class CpuMetrics {
        private double usagePercent;
        private double[] loadAverage = new double[3];
        private double temperature;
        private int processCount;
    }

    @Getter @Setter
    public static class MemoryMetrics {
        private long totalBytes;
        private long usedBytes;
        private long availableBytes;
        private long cachedBytes;
        private long bufferBytes;
        private double usagePercent;
    }

    @Getter @Setter
    public static class StorageMetrics {
        private String path;
        private long totalBytes;
        private long usedBytes;
        private long availableBytes;
        private double usagePercent;
    }

    @Getter @Setter
    public static class NetworkMetrics {
        private long downloadBytesPerSecond;
        private long uploadBytesPerSecond;
    }

    @Getter @Setter
    public static class SystemMetrics2 {
        private long uptimeSeconds;
    }
}