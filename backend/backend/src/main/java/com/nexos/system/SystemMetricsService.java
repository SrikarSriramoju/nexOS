package com.nexos.system;

import com.nexos.common.PathTraversalException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

@Service
@RequiredArgsConstructor
@Slf4j
public class SystemMetricsService {

    @Value("${nexos.filesystem.root:/DATA}")
    private String filesystemRoot;

    private final AtomicReference<long[]> lastCpuTimes = new AtomicReference<>(new long[0]);
    private final AtomicReference<Long> lastNetworkRx = new AtomicReference<>(0L);
    private final AtomicReference<Long> lastNetworkTx = new AtomicReference<>(0L);
    private final AtomicReference<Instant> lastCollectTime = new AtomicReference<>(Instant.now());

    private final boolean isLinux = System.getProperty("os.name").toLowerCase().contains("linux");
    private final boolean isWindows = System.getProperty("os.name").toLowerCase().contains("windows");

    public SystemInfo getSystemInfo() throws IOException {
        String hostname = getHostname();
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        long uptimeSeconds = getUptimeSeconds();
        String cpuModel = getCpuModel();
        int cpuCores = Runtime.getRuntime().availableProcessors();
        long totalMemoryBytes = getTotalMemory(osBean);

        FileStore fileStore = getFileStore();
        long filesystemTotalBytes = fileStore.getTotalSpace();
        long filesystemUsableBytes = fileStore.getUsableSpace();

        return SystemInfo.builder()
                .hostname(hostname)
                .osName(System.getProperty("os.name"))
                .osVersion(System.getProperty("os.version"))
                .osArch(System.getProperty("os.arch"))
                .kernelVersion(getKernelVersion())
                .uptimeSeconds(uptimeSeconds)
                .cpuModel(cpuModel)
                .cpuCores(cpuCores)
                .totalMemoryBytes(totalMemoryBytes)
                .filesystemRoot(filesystemRoot)
                .filesystemTotalBytes(filesystemTotalBytes)
                .filesystemFreeBytes(filesystemUsableBytes)
                .build();
    }

    public SystemMetrics collectMetrics() {
        SystemMetrics metrics = new SystemMetrics();
        metrics.setTimestamp(Instant.now().toEpochMilli());

        // CPU
        collectCpuMetrics(metrics.getCpu());

        // Memory
        collectMemoryMetrics(metrics.getMemory());

        // Storage
        collectStorageMetrics(metrics.getStorage());

        // Network
        collectNetworkMetrics(metrics.getNetwork());

        // System
        metrics.getSystem().setUptimeSeconds(getUptimeSeconds());

        return metrics;
    }

    private void collectCpuMetrics(SystemMetrics.CpuMetrics cpu) {
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
            try {
                cpu.setUsagePercent(sunOsBean.getCpuLoad() * 100.0);
            } catch (Exception e) {
                // Not available on all platforms
            }
            double loadAvg = sunOsBean.getSystemLoadAverage();
            if (loadAvg >= 0) {
                cpu.setLoadAverage(new double[]{loadAvg, 0.0, 0.0}); // Only 1-min available on some platforms
            }
            try {
                java.lang.reflect.Method method = sunOsBean.getClass().getMethod("getProcessCount");
                cpu.setProcessCount((int) method.invoke(sunOsBean));
            } catch (Exception e) {
                // Not available on all platforms
            }
        } else if (isLinux) {
            // Linux fallback: read /proc/stat
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/stat"));
                for (String line : lines) {
                    if (line.startsWith("cpu ")) {
                        String[] parts = line.trim().split("\\s+");
                        long[] times = new long[parts.length - 1];
                        for (int i = 1; i < parts.length; i++) {
                            times[i - 1] = Long.parseLong(parts[i]);
                        }
                        long idle = times[3];
                        long total = 0;
                        for (long t : times) total += t;

                        long[] lastTimes = lastCpuTimes.get();
                        if (lastTimes.length == times.length) {
                            long idleDelta = idle - lastTimes[3];
                            long totalDelta = total - sum(lastTimes);
                            if (totalDelta > 0) {
                                cpu.setUsagePercent(100.0 - (100.0 * idleDelta / totalDelta));
                            }
                        }
                        lastCpuTimes.set(times);
                        break;
                    }
                }
            } catch (IOException e) {
                log.debug("Could not read /proc/stat: {}", e.getMessage());
            }
        } else {
            // Windows/other: use OS MXBean or fallback
            try {
                cpu.setUsagePercent(osBean.getSystemLoadAverage() >= 0 ? osBean.getSystemLoadAverage() * 100 : 0);
            } catch (Exception e) {
                cpu.setUsagePercent(0);
            }
        }

        // CPU temperature (Linux specific)
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/sys/class/thermal/thermal_zone0/temp"));
                if (!lines.isEmpty()) {
                    long temp = Long.parseLong(lines.get(0).trim());
                    cpu.setTemperature(temp / 1000.0); // Convert from millidegrees
                }
            } catch (IOException e) {
                // Not available
            }
        }
    }

    private void collectMemoryMetrics(SystemMetrics.MemoryMetrics memory) {
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        long totalMemoryBytes = getTotalMemory(osBean);
        long freeMemoryBytes = getFreeMemory(osBean);

        memory.setTotalBytes(totalMemoryBytes);
        memory.setAvailableBytes(freeMemoryBytes);
        memory.setUsedBytes(totalMemoryBytes - freeMemoryBytes);
        memory.setUsagePercent(totalMemoryBytes > 0 ?
                (double) memory.getUsedBytes() / totalMemoryBytes * 100.0 : 0.0);

        // Try to get cached/buffered memory from /proc/meminfo (Linux only)
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/meminfo"));
                for (String line : lines) {
                    if (line.startsWith("Cached:")) {
                        memory.setCachedBytes(parseKbToBytes(line));
                    } else if (line.startsWith("Buffers:")) {
                        memory.setBufferBytes(parseKbToBytes(line));
                    }
                }
            } catch (IOException e) {
                log.debug("Could not read /proc/meminfo: {}", e.getMessage());
            }
        }
    }

    private long getTotalMemory(OperatingSystemMXBean osBean) {
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
            return sunOsBean.getTotalPhysicalMemorySize();
        }
        // Fallback: read from /proc/meminfo (Linux only)
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/meminfo"));
                for (String line : lines) {
                    if (line.startsWith("MemTotal:")) {
                        return parseKbToBytes(line);
                    }
                }
            } catch (IOException e) {
                log.debug("Could not read /proc/meminfo: {}", e.getMessage());
            }
        }
        return 0;
    }

    private long getFreeMemory(OperatingSystemMXBean osBean) {
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
            return sunOsBean.getFreePhysicalMemorySize();
        }
        // Fallback: read from /proc/meminfo (Linux only)
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/meminfo"));
                for (String line : lines) {
                    if (line.startsWith("MemAvailable:") || line.startsWith("MemFree:")) {
                        return parseKbToBytes(line);
                    }
                }
            } catch (IOException e) {
                log.debug("Could not read /proc/meminfo: {}", e.getMessage());
            }
        }
        return 0;
    }

    private void collectStorageMetrics(SystemMetrics.StorageMetrics storage) {
        storage.setPath(filesystemRoot);
        try {
            FileStore fileStore = getFileStore();
            storage.setTotalBytes(fileStore.getTotalSpace());
            long usable = fileStore.getUsableSpace();
            storage.setAvailableBytes(usable);
            storage.setUsedBytes(fileStore.getTotalSpace() - usable);
            storage.setUsagePercent(fileStore.getTotalSpace() > 0 ?
                    (double) storage.getUsedBytes() / fileStore.getTotalSpace() * 100.0 : 0.0);
        } catch (IOException e) {
            log.debug("Could not get filesystem stats: {}", e.getMessage());
        }
    }

    private void collectNetworkMetrics(SystemMetrics.NetworkMetrics network) {
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/net/dev"));
                long rx = 0, tx = 0;

                for (String line : lines) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length >= 10) {
                        if (!parts[0].equals("lo:")) { // Exclude loopback
                            rx += Long.parseLong(parts[1]);
                            tx += Long.parseLong(parts[9]);
                        }
                    }
                }

                Instant now = Instant.now();
                Instant lastTime = lastCollectTime.getAndSet(now);
                long lastRx = lastNetworkRx.getAndSet(rx);
                long lastTx = lastNetworkTx.getAndSet(tx);

                long timeDelta = java.time.Duration.between(lastTime, now).toMillis();
                if (timeDelta > 0) {
                    network.setDownloadBytesPerSecond((rx - lastRx) * 1000 / timeDelta);
                    network.setUploadBytesPerSecond((tx - lastTx) * 1000 / timeDelta);
                } else {
                    network.setDownloadBytesPerSecond(0);
                    network.setUploadBytesPerSecond(0);
                }
            } catch (IOException e) {
                log.debug("Could not read /proc/net/dev: {}", e.getMessage());
            }
        } else {
            // Windows/other: network metrics not available
            network.setDownloadBytesPerSecond(0);
            network.setUploadBytesPerSecond(0);
        }
    }

    private String getHostname() {
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/etc/hostname"));
                if (!lines.isEmpty()) return lines.get(0).trim();
            } catch (IOException e) {
                // fallback
            }
        }
        return System.getenv("HOSTNAME") != null ? System.getenv("HOSTNAME") :
               System.getenv("COMPUTERNAME") != null ? System.getenv("COMPUTERNAME") : "localhost";
    }

    private long getUptimeSeconds() {
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/uptime"));
                if (!lines.isEmpty()) {
                    String[] parts = lines.get(0).split("\\s+");
                    return (long) Double.parseDouble(parts[0]);
                }
            } catch (IOException e) {
                // fallback
            }
        }
        return (System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime()) / 1000;
    }

    private String getCpuModel() {
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/cpuinfo"));
                for (String line : lines) {
                    if (line.startsWith("model name")) {
                        return line.split(":")[1].trim();
                    }
                }
            } catch (IOException e) {
                // fallback
            }
        }
        return System.getProperty("os.arch");
    }

    private String getKernelVersion() {
        if (isLinux) {
            try {
                List<String> lines = Files.readAllLines(Paths.get("/proc/version"));
                if (!lines.isEmpty()) {
                    return lines.get(0).split(" ")[2]; // Linux version
                }
            } catch (IOException e) {
                // fallback
            }
        }
        return System.getProperty("os.version");
    }

    private FileStore getFileStore() throws IOException {
        Path rootPath = Paths.get(filesystemRoot);
        if (!Files.exists(rootPath)) {
            // Create if doesn't exist
            Files.createDirectories(rootPath);
        }
        return Files.getFileStore(rootPath);
    }

    private long parseKbToBytes(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length >= 2) {
            return Long.parseLong(parts[1]) * 1024;
        }
        return 0;
    }

    private long sum(long[] arr) {
        long sum = 0;
        for (long v : arr) sum += v;
        return sum;
    }
}