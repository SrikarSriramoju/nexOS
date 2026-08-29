package com.nexos.system;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;

/**
 * Reads real-time system metrics from Linux pseudo-filesystems (/proc, /sys)
 * and falls back to zeros on non-Linux or restricted environments so the
 * dashboard never crashes — it just shows stale/unavailable data.
 *
 * Indirection points (readLines, setDataRoot) are exposed `protected` so unit
 * tests can substitute temp files for /proc and avoid hard-coupling the test
 * to the host's real /proc contents.
 */
@Service
public class SystemMetricsService {

    private static final Path PROC_STAT    = Path.of("/proc/stat");
    private static final Path PROC_MEMINFO = Path.of("/proc/meminfo");
    private static final Path PROC_NET_DEV = Path.of("/proc/net/dev");
    private static final Path PROC_UPTIME  = Path.of("/proc/uptime");
    private static final Path PROC_VERSION = Path.of("/proc/version");
    private static final Path ETC_HOSTNAME = Path.of("/etc/hostname");
    private static final String DEFAULT_DATA_ROOT = "/DATA";

    private String dataRoot = DEFAULT_DATA_ROOT;

    // ── Indirection hooks (override in tests) ────────────────────────────────

    protected Stream<String> readLines(Path path) throws IOException {
        return Files.lines(path);
    }

    protected String readString(Path path) throws IOException {
        return Files.readString(path);
    }

    /** Override in tests. Default is "/DATA". */
    public void setDataRoot(String dataRoot) {
        this.dataRoot = dataRoot;
    }

    // ── CPU ────────────────────────────────────────────────────────────────────

    /** Returns overall CPU utilisation as a fraction 0–1, or empty if unreadable. */
    public Optional<Double> getCpuUsage() {
        try (var lines = readLines(PROC_STAT)) {
            long user = 0, nice = 0, system = 0, idle = 0, iowait = 0,
                 irq = 0, softirq = 0, steal = 0;
            boolean found = false;
            for (String line : (Iterable<String>) lines::iterator) {
                if (!line.startsWith("cpu ")) continue;
                String[] parts = line.split("\\s+");
                user    = Long.parseLong(parts[1]);
                nice    = Long.parseLong(parts[2]);
                system  = Long.parseLong(parts[3]);
                idle    = Long.parseLong(parts[4]);
                iowait  = parts.length > 5 ? Long.parseLong(parts[5]) : 0;
                irq     = parts.length > 6 ? Long.parseLong(parts[6]) : 0;
                softirq = parts.length > 7 ? Long.parseLong(parts[7]) : 0;
                steal   = parts.length > 8 ? Long.parseLong(parts[8]) : 0;
                found = true;
                break;
            }
            if (!found) return Optional.empty();
            long total  = user + nice + system + idle + iowait + irq + softirq + steal;
            long active = user + nice + system + iowait + irq + softirq + steal;
            if (total == 0) return Optional.empty();
            return Optional.of((double) active / total);
        } catch (IOException | NumberFormatException | IndexOutOfBoundsException e) {
            return Optional.empty();
        }
    }

    // ── Memory ────────────────────────────────────────────────────────────────

    /** Returns (used bytes, total bytes) or empty if unreadable. */
    public Optional<MemoryMetrics> getMemoryMetrics() {
        try (var lines = readLines(PROC_MEMINFO)) {
            long total = 0, available = 0;
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.startsWith("MemTotal:"))       total      = parseKib(line);
                else if (line.startsWith("MemAvailable:")) available = parseKib(line);
                if (total > 0 && available > 0) break;
            }
            if (total == 0) return Optional.empty();
            long used = total - available;
            return Optional.of(new MemoryMetrics(used * 1024, total * 1024));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static long parseKib(String line) {
        // "MemTotal:       16384000 kB" → [MemTotal:, 16384000, kB]
        String[] parts = line.split("\\s+");
        return Long.parseLong(parts[1]);
    }

    // ── Storage ───────────────────────────────────────────────────────────────

    /** Returns (used bytes, total bytes) for the data-root mount, or empty. */
    public Optional<StorageMetrics> getStorageMetrics() {
        try {
            var fs = Files.getFileStore(Paths.get(dataRoot));
            long total       = fs.getTotalSpace();
            long unallocated = fs.getUnallocatedSpace();
            if (total == 0) return Optional.empty();
            long used = total - unallocated;
            return Optional.of(new StorageMetrics(used, total));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    // ── Network ───────────────────────────────────────────────────────────────

    /** Returns (bytes received, bytes sent) aggregated across all interfaces, or empty. */
    public Optional<NetworkMetrics> getNetworkMetrics() {
        try (var lines = readLines(PROC_NET_DEV)) {
            long rx = 0, tx = 0;
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.startsWith("Inter-") || line.startsWith(" face") ||
                    line.trim().isEmpty()) continue;
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String[] parts = line.substring(colon + 1).trim().split("\\s+");
                if (parts.length >= 10) {
                    rx += Long.parseLong(parts[0]);  // bytes received
                    tx += Long.parseLong(parts[8]);  // bytes transmitted
                }
            }
            return Optional.of(new NetworkMetrics(rx, tx));
        } catch (IOException | NumberFormatException | IndexOutOfBoundsException e) {
            return Optional.empty();
        }
    }

    // ── Uptime ───────────────────────────────────────────────────────────────

    /** Returns uptime in seconds, or empty. */
    public OptionalLong getUptimeSeconds() {
        try {
            String content = readString(PROC_UPTIME).trim();
            double seconds = Double.parseDouble(content.split("\\s+")[0]);
            return OptionalLong.of((long) seconds);
        } catch (IOException | NumberFormatException | IndexOutOfBoundsException e) {
            return OptionalLong.empty();
        }
    }

    // ── Hostname / kernel ────────────────────────────────────────────────────

    public String getHostname() {
        try {
            return readString(ETC_HOSTNAME).trim();
        } catch (IOException e) {
            try { return java.net.InetAddress.getLocalHost().getHostName(); }
            catch (Exception ignored) { return "unknown"; }
        }
    }

    public String getKernelVersion() {
        try {
            return readString(PROC_VERSION).trim();
        } catch (IOException e) {
            return "unknown";
        }
    }

    // ── Record types ─────────────────────────────────────────────────────────

    public record MemoryMetrics  (long usedBytes, long totalBytes) {}
    public record StorageMetrics (long usedBytes, long totalBytes) {}
    public record NetworkMetrics (long rxBytes,   long txBytes)   {}
}
