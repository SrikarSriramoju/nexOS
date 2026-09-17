package com.nexos.system;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.stream.Stream;

/** Read-only CPU temperature telemetry from Linux thermal zones and hwmon. */
@Service
public class ThermalMetricsService {
    private static final Path THERMAL_ROOT = Path.of("/sys/class/thermal");
    private static final Path HWMON_ROOT = Path.of("/sys/class/hwmon");

    public List<CpuTemperature> getCpuTemperatures() {
        List<CpuTemperature> temperatures = readThermalZones();
        if (!temperatures.isEmpty()) return temperatures;
        return readCoretempHwmon();
    }

    private List<CpuTemperature> readThermalZones() {
        List<CpuTemperature> result = new ArrayList<>();
        try (Stream<Path> zones = Files.list(THERMAL_ROOT)) {
            zones.filter(path -> path.getFileName().toString().startsWith("thermal_zone"))
                    .sorted()
                    .forEach(zone -> {
                        String type = read(zone.resolve("type")).orElse("");
                        if (!isCpuSensor(type)) return;
                        OptionalLong raw = readLong(zone.resolve("temp"));
                        if (raw.isPresent()) result.add(new CpuTemperature(type, raw.getAsLong() / 1000.0));
                    });
        } catch (IOException ignored) { }
        return result.stream()
                .filter(value -> Double.isFinite(value.temperatureC()))
                .sorted(Comparator.comparing(CpuTemperature::label))
                .toList();
    }

    private List<CpuTemperature> readCoretempHwmon() {
        List<CpuTemperature> result = new ArrayList<>();
        try (Stream<Path> entries = Files.list(HWMON_ROOT)) {
            for (Path hwmon : entries.sorted().toList()) {
                String name = read(hwmon.resolve("name")).orElse("").toLowerCase(Locale.ROOT);
                if (!name.contains("coretemp") && !name.contains("k10temp") && !name.contains("zenpower")) continue;
                try (Stream<Path> sensors = Files.list(hwmon)) {
                    for (Path sensor : sensors.sorted().toList()) {
                        String file = sensor.getFileName().toString();
                        if (!file.matches("temp\\d+_input")) continue;
                        OptionalLong raw = readLong(sensor);
                        if (raw.isEmpty()) continue;
                        String label = read(sensor.resolveSibling(file.replace("_input", "_label"))).orElse(name);
                        result.add(new CpuTemperature(label, raw.getAsLong() / 1000.0));
                    }
                }
            }
        } catch (IOException ignored) { }
        return result.stream()
                .filter(value -> Double.isFinite(value.temperatureC()))
                .sorted(Comparator.comparing(CpuTemperature::label))
                .toList();
    }

    private static boolean isCpuSensor(String type) {
        String normalized = type.toLowerCase(Locale.ROOT);
        return normalized.contains("cpu")
                || normalized.contains("x86_pkg")
                || normalized.contains("coretemp")
                || normalized.contains("k10temp")
                || normalized.contains("zenpower")
                || normalized.contains("soc");
    }

    private static java.util.Optional<String> read(Path path) {
        try { return java.util.Optional.of(Files.readString(path).trim()); }
        catch (IOException ignored) { return java.util.Optional.empty(); }
    }

    private static OptionalLong readLong(Path path) {
        try { return OptionalLong.of(Long.parseLong(Files.readString(path).trim())); }
        catch (IOException | NumberFormatException ignored) { return OptionalLong.empty(); }
    }

    public record CpuTemperature(String label, double temperatureC) {}
}
