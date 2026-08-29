package com.nexos.system;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hermetic unit tests for SystemMetricsService.
 * All /proc file reads are redirected to temp files via the protected readLines()
 * override so these tests never touch the real /proc on the host machine.
 */
class SystemMetricsServiceTest {

    @TempDir
    Path tempDir;

    private TestableMetricsService service;

    /** A subclass that redirects /proc reads to temp files. */
    private static class TestableMetricsService extends SystemMetricsService {

        /** Map of "real /proc path" → "redirected temp file path". */
        java.util.Map<Path, Path> redirects = new java.util.HashMap<>();

        void wire(Path tempDir) {
            redirects.put(Path.of("/proc/stat"),    tempDir.resolve("stat"));
            redirects.put(Path.of("/proc/meminfo"), tempDir.resolve("meminfo"));
            redirects.put(Path.of("/proc/net/dev"), tempDir.resolve("net_dev"));
            redirects.put(Path.of("/proc/uptime"),  tempDir.resolve("uptime"));
            redirects.put(Path.of("/proc/version"), tempDir.resolve("version"));
            redirects.put(Path.of("/etc/hostname"), tempDir.resolve("hostname"));
        }

        @Override
        protected java.util.stream.Stream<String> readLines(Path path) throws IOException {
            Path redirected = redirects.get(path);
            if (redirected != null) return Files.lines(redirected);
            return super.readLines(path);
        }

        @Override
        protected String readString(Path path) throws IOException {
            Path redirected = redirects.get(path);
            if (redirected != null) return Files.readString(redirected);
            return super.readString(path);
        }
    }

    @BeforeEach
    void setUp() {
        service = new TestableMetricsService();
        service.wire(tempDir);
    }

    // ── CPU ──────────────────────────────────────────────────────────────────

    @Test
    void cpuUsage_parsesAggregateLine() {
        write("stat", "cpu  1000 200 300 5000 100 50 30 10\n");
        // total = 6680, active = 1000+200+300+100+50+30+10 = 1690 → ~0.253
        Optional<Double> cpu = service.getCpuUsage();
        assertTrue(cpu.isPresent());
        assertTrue(cpu.get() >= 0.24 && cpu.get() <= 0.26);
    }

    @Test
    void cpuUsage_ignoresPerCpuLines() {
        write("stat",
            "cpu  1000 200 300 5000 100 50 30 10\n" +
            "cpu0 500 100 150 2500 50 25 15 5\n"
        );
        // Must still read the aggregate "cpu " line
        assertTrue(service.getCpuUsage().isPresent());
    }

    @Test
    void cpuUsage_returnsEmptyOnMalformedInput() {
        write("stat", "not a cpu line at all\n");
        assertFalse(service.getCpuUsage().isPresent());
    }

    // ── Memory ────────────────────────────────────────────────────────────────

    @Test
    void memoryMetrics_parsesMemTotalAndMemAvailable() {
        write("meminfo",
            "MemTotal:       16384000 kB\n" +
            "MemFree:        8192000 kB\n" +
            "MemAvailable:   10240000 kB\n" +
            "Buffers:        2048000 kB\n"
        );
        // used = 16384000 - 10240000 = 6144000 KB → bytes
        var mem = service.getMemoryMetrics();
        assertTrue(mem.isPresent());
        assertEquals(16_384_000L * 1024, mem.get().totalBytes());
        assertEquals(6_144_000L  * 1024, mem.get().usedBytes());
    }

    @Test
    void memoryMetrics_returnsEmptyWhenMemTotalMissing() {
        write("meminfo", "MemFree: 8192000 kB\n");
        assertFalse(service.getMemoryMetrics().isPresent());
    }

    // ── Uptime ─────────────────────────────────────────────────────────────

    @Test
    void uptimeSeconds_parsesFloatingPointSeconds() {
        write("uptime", "12345.67 999.99\n");
        assertEquals(12345L, service.getUptimeSeconds().getAsLong());
    }

    @Test
    void uptimeSeconds_returnsEmptyOnNonNumericFile() {
        write("uptime", "not a number\n");
        assertFalse(service.getUptimeSeconds().isPresent());
    }

    // ── Network ───────────────────────────────────────────────────────────

    @Test
    void networkMetrics_sumsMultipleInterfaces() {
        write("net_dev",
            "Inter-|   Receive                                                |  Transmit\n" +
            " face |bytes    packets errs drop fifo frame giant compressed    |bytes    packets errs drop fifo frame giant compressed\n" +
            "  eth0: 1234567890 1000000    0    0    0     0    0         0  987654321  500000    0    0    0     0    0         0\n" +
            "  wlan0:  111111111   50000    0    0    0     0    0         0  22222222   10000    0    0    0     0    0         0\n"
        );
        var net = service.getNetworkMetrics();
        assertTrue(net.isPresent());
        assertEquals(1_345_679_001L, net.get().rxBytes());
        assertEquals(1_009_876_543L, net.get().txBytes());
    }

    @Test
    void networkMetrics_skipsHeaderLines() {
        write("net_dev",
            "Inter-|   Receive\n" +
            " face |bytes\n" +
            "    lo: 1000 10    0    0    0     0    0         0  2000 10    0    0    0     0    0         0\n"
        );
        var net = service.getNetworkMetrics();
        assertTrue(net.isPresent());
        assertEquals(1000L, net.get().rxBytes());
        assertEquals(2000L, net.get().txBytes());
    }

    // ── Hostname / kernel ─────────────────────────────────────────────────

    @Test
    void hostname_readsEtcHostname() {
        write("hostname", "test-server\n");
        assertEquals("test-server", service.getHostname());
    }

    @Test
    void kernelVersion_readsProcVersion() {
        write("version", "Linux version 6.1.0-rpi4lts (gcc version 12.2.0)\n");
        assertTrue(service.getKernelVersion().contains("Linux version 6.1.0"));
    }

    // ── Storage fallback ──────────────────────────────────────────────────

    @Test
    void storageMetrics_returnsEmptyWhenDataRootUnreadable() {
        service.setDataRoot("/nonexistent/that/does/not/exist");
        assertFalse(service.getStorageMetrics().isPresent());
    }

    // ── Helper ────────────────────────────────────────────────────────────

    private void write(String filename, String content) {
        try {
            Files.writeString(tempDir.resolve(filename), content);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
