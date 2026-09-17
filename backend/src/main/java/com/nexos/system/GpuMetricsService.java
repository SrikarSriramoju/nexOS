package com.nexos.system;

import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Read-only GPU, thermal and power telemetry from Linux sysfs and NVIDIA's
 * fixed nvidia-smi query interface. Missing sensors are represented as null
 * values instead of guessed values.
 */
@Service
public class GpuMetricsService {

    private static final Path DRM_ROOT = Path.of("/sys/class/drm");
    private static final Path POWER_ROOT = Path.of("/sys/class/power_supply");
    private static final Pattern CARD = Pattern.compile("card\\d+");
    private static final Duration NVIDIA_TIMEOUT = Duration.ofSeconds(2);

    public List<GpuMetrics> getGpuMetrics() {
        List<GpuMetrics> result = new ArrayList<>();
        result.addAll(readDrmGpus());
        mergeNvidiaMetrics(result);
        return result.stream()
                .sorted(Comparator.comparing(GpuMetrics::type).thenComparing(GpuMetrics::name))
                .toList();
    }

    /**
     * Reports a measured system-level power source when Linux exposes one.
     * On laptops this is normally battery discharge/charge power, not wall
     * power. It is therefore explicitly labelled by the source.
     */
    public SystemPower getSystemPower() {
        try (Stream<Path> entries = Files.list(POWER_ROOT)) {
            for (Path entry : entries.sorted().toList()) {
                String type = read(entry.resolve("type")).orElse("");
                if (!"Battery".equalsIgnoreCase(type)) continue;
                OptionalLong powerNow = readLong(entry.resolve("power_now"));
                if (powerNow.isPresent()) {
                    return new SystemPower(powerNow.getAsLong() / 1_000_000.0, "battery");
                }
                OptionalLong voltageNow = readLong(entry.resolve("voltage_now"));
                OptionalLong currentNow = readLong(entry.resolve("current_now"));
                if (voltageNow.isPresent() && currentNow.isPresent()) {
                    double watts = voltageNow.getAsLong() * currentNow.getAsLong() / 1_000_000_000_000.0;
                    return new SystemPower(watts, "battery-derived");
                }
            }
        } catch (IOException ignored) {
            // Sensor unavailable.
        }
        return new SystemPower(null, "unavailable");
    }

    private List<GpuMetrics> readDrmGpus() {
        List<GpuMetrics> result = new ArrayList<>();
        try (Stream<Path> entries = Files.list(DRM_ROOT)) {
            entries.filter(path -> CARD.matcher(path.getFileName().toString()).matches())
                    .sorted()
                    .forEach(card -> readDrmGpu(card).ifPresent(result::add));
        } catch (IOException ignored) {
            // Non-Linux or inaccessible sysfs.
        }
        return result;
    }

    private java.util.Optional<GpuMetrics> readDrmGpu(Path card) {
        Path device = card.resolve("device");
        String vendor = read(device.resolve("vendor")).orElse("").toLowerCase(Locale.ROOT);
        String driver = readLinkName(device.resolve("driver")).orElse("");
        if (!isGpuVendor(vendor) && driver.isBlank()) return java.util.Optional.empty();

        String name = read(device.resolve("product_name"))
                .or(() -> read(device.resolve("uevent")).flatMap(this::parseProductName))
                .orElseGet(() -> vendorName(vendor) + " GPU");
        String type = isLikelyIntegrated(device, vendor) ? "Integrated" : "Dedicated";
        SensorValues sensors = readHwmon(device);

        Long vramUsed = readFirstLong(device, "mem_info_vram_used", "mem_info_vis_vram_used");
        Long vramTotal = readFirstLong(device, "mem_info_vram_total", "mem_info_vis_vram_total");

        return java.util.Optional.of(new GpuMetrics(
                card.getFileName().toString(), name, vendorName(vendor), type,
                null, vramUsed, vramTotal, sensors.temperatureC, sensors.powerWatts,
                driver, null
        ));
    }

    private void mergeNvidiaMetrics(List<GpuMetrics> result) {
        List<GpuMetrics> nvidia = readNvidiaSmi();
        if (nvidia.isEmpty()) return;

        result.removeIf(gpu -> "NVIDIA".equalsIgnoreCase(gpu.vendor()));
        result.addAll(nvidia);
    }

    private List<GpuMetrics> readNvidiaSmi() {
        List<GpuMetrics> result = new ArrayList<>();
        Process process = null;
        try {
            process = new ProcessBuilder(
                    "nvidia-smi",
                    "--query-gpu=index,name,utilization.gpu,memory.used,memory.total,temperature.gpu,power.draw,power.limit",
                    "--format=csv,noheader,nounits"
            ).redirectErrorStream(true).start();

            if (!process.waitFor(NVIDIA_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return result;
            }
            if (process.exitValue() != 0) return result;

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] fields = line.split(",\\s*", -1);
                    if (fields.length < 8) continue;
                    result.add(new GpuMetrics(
                            "nvidia-" + fields[0].trim(),
                            fields[1].trim(),
                            "NVIDIA",
                            "Dedicated",
                            parseDouble(fields[2]),
                            parseMegabytes(fields[3]),
                            parseMegabytes(fields[4]),
                            parseDouble(fields[5]),
                            parseDouble(fields[6]),
                            "nvidia",
                            parseDouble(fields[7])
                    ));
                }
            }
        } catch (IOException | InterruptedException ignored) {
            if (process != null) process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        return result;
    }

    private SensorValues readHwmon(Path device) {
        try (Stream<Path> links = Files.list(device.resolve("hwmon"))) {
            for (Path hwmon : links.toList()) {
                Double temperature = null;
                Double power = null;
                try (Stream<Path> sensors = Files.list(hwmon)) {
                    List<Path> files = sensors.toList();
                    for (Path file : files) {
                        String name = file.getFileName().toString();
                        if (temperature == null && name.matches("temp\\d+_input")) {
                            temperature = readLong(file).stream().mapToDouble(v -> v / 1000.0).findFirst().orElse(Double.NaN);
                        }
                        if (power == null && name.matches("power\\d+_input")) {
                            power = readLong(file).stream().mapToDouble(v -> v / 1_000_000.0).findFirst().orElse(Double.NaN);
                        }
                    }
                }
                if (temperature != null || power != null) return new SensorValues(clean(temperature), clean(power));
            }
        } catch (IOException ignored) {
            // Some drivers do not expose hwmon through the DRM device.
        }
        return new SensorValues(null, null);
    }

    private static boolean isGpuVendor(String vendor) {
        return vendor.contains("0x8086") || vendor.contains("0x10de") || vendor.contains("0x1002");
    }

    private static boolean isLikelyIntegrated(Path device, String vendor) {
        if (vendor.contains("0x8086")) return true;
        return read(device.resolve("boot_vga")).map("1"::equals).orElse(false);
    }

    private static String vendorName(String vendor) {
        if (vendor.contains("0x8086")) return "Intel";
        if (vendor.contains("0x10de")) return "NVIDIA";
        if (vendor.contains("0x1002")) return "AMD";
        return "Unknown";
    }

    private Long readFirstLong(Path device, String... names) {
        for (String name : names) {
            OptionalLong value = readLong(device.resolve(name));
            if (value.isPresent()) return value.getAsLong();
        }
        return null;
    }

    private java.util.Optional<String> parseProductName(String uevent) {
        return uevent.lines()
                .filter(line -> line.startsWith("PRODUCT_NAME="))
                .map(line -> line.substring("PRODUCT_NAME=".length()).trim())
                .findFirst();
    }

    private static java.util.Optional<String> read(Path path) {
        try {
            return java.util.Optional.of(Files.readString(path).trim());
        } catch (IOException ignored) {
            return java.util.Optional.empty();
        }
    }

    private static OptionalLong readLong(Path path) {
        try {
            return OptionalLong.of(Long.parseLong(Files.readString(path).trim()));
        } catch (IOException | NumberFormatException ignored) {
            return OptionalLong.empty();
        }
    }

    private static java.util.Optional<String> readLinkName(Path path) {
        try {
            return java.util.Optional.ofNullable(Files.readSymbolicLink(path).getFileName()).map(Path::toString);
        } catch (IOException ignored) {
            return java.util.Optional.empty();
        }
    }

    private static Double parseDouble(String value) {
        try {
            double parsed = Double.parseDouble(value.trim());
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long parseMegabytes(String value) {
        Double mb = parseDouble(value);
        return mb == null ? null : Math.round(mb * 1024 * 1024);
    }

    private static Double clean(Double value) {
        return value != null && Double.isFinite(value) ? value : null;
    }

    public record GpuMetrics(
            String id,
            String name,
            String vendor,
            String type,
            Double utilizationPercent,
            Long vramUsedBytes,
            Long vramTotalBytes,
            Double temperatureC,
            Double powerWatts,
            String driver,
            Double powerLimitWatts
    ) {}

    public record SystemPower(Double watts, String source) {}
}
