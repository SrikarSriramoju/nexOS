package com.nexos.system;

import lombok.Getter;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;

@Getter
public class SystemInfo {
    private final String hostname;
    private final String osName;
    private final String osVersion;
    private final String osArch;
    private final String kernelVersion;
    private final long uptimeSeconds;
    private final String cpuModel;
    private final int cpuCores;
    private final long totalMemoryBytes;
    private final String filesystemRoot;
    private final long filesystemTotalBytes;
    private final long filesystemFreeBytes;

    private SystemInfo(Builder builder) {
        this.hostname = builder.hostname;
        this.osName = builder.osName;
        this.osVersion = builder.osVersion;
        this.osArch = builder.osArch;
        this.kernelVersion = builder.kernelVersion;
        this.uptimeSeconds = builder.uptimeSeconds;
        this.cpuModel = builder.cpuModel;
        this.cpuCores = builder.cpuCores;
        this.totalMemoryBytes = builder.totalMemoryBytes;
        this.filesystemRoot = builder.filesystemRoot;
        this.filesystemTotalBytes = builder.filesystemTotalBytes;
        this.filesystemFreeBytes = builder.filesystemFreeBytes;
    }

    public long getAvailableMemoryBytes() {
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
            return sunOsBean.getFreePhysicalMemorySize();
        }
        return totalMemoryBytes / 4; // fallback estimate
    }

    public long getUsedMemoryBytes() {
        return totalMemoryBytes - getAvailableMemoryBytes();
    }

    public double getMemoryUsagePercent() {
        long used = getUsedMemoryBytes();
        return totalMemoryBytes > 0 ? (double) used / totalMemoryBytes * 100.0 : 0.0;
    }

    public double getFilesystemUsagePercent() {
        return filesystemTotalBytes > 0 ? (double) (filesystemTotalBytes - filesystemFreeBytes) / filesystemTotalBytes * 100.0 : 0.0;
    }

    public long getFilesystemUsedBytes() {
        return filesystemTotalBytes - filesystemFreeBytes;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String hostname;
        private String osName;
        private String osVersion;
        private String osArch;
        private String kernelVersion;
        private long uptimeSeconds;
        private String cpuModel;
        private int cpuCores;
        private long totalMemoryBytes;
        private String filesystemRoot;
        private long filesystemTotalBytes;
        private long filesystemFreeBytes;

        public Builder hostname(String hostname) { this.hostname = hostname; return this; }
        public Builder osName(String osName) { this.osName = osName; return this; }
        public Builder osVersion(String osVersion) { this.osVersion = osVersion; return this; }
        public Builder osArch(String osArch) { this.osArch = osArch; return this; }
        public Builder kernelVersion(String kernelVersion) { this.kernelVersion = kernelVersion; return this; }
        public Builder uptimeSeconds(long uptimeSeconds) { this.uptimeSeconds = uptimeSeconds; return this; }
        public Builder cpuModel(String cpuModel) { this.cpuModel = cpuModel; return this; }
        public Builder cpuCores(int cpuCores) { this.cpuCores = cpuCores; return this; }
        public Builder totalMemoryBytes(long totalMemoryBytes) { this.totalMemoryBytes = totalMemoryBytes; return this; }
        public Builder filesystemRoot(String filesystemRoot) { this.filesystemRoot = filesystemRoot; return this; }
        public Builder filesystemTotalBytes(long filesystemTotalBytes) { this.filesystemTotalBytes = filesystemTotalBytes; return this; }
        public Builder filesystemFreeBytes(long filesystemFreeBytes) { this.filesystemFreeBytes = filesystemFreeBytes; return this; }

        public SystemInfo build() {
            return new SystemInfo(this);
        }
    }
}