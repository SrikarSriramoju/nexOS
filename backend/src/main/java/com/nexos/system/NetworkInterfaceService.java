package com.nexos.system;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.NetworkInterface;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;

/** Reads basic per-interface network state without invoking shell commands. */
@Service
public class NetworkInterfaceService {

    private static final Path SYS_NET = Path.of("/sys/class/net");

    public List<NetworkInterfaceInfo> getInterfaces() {
        try {
            List<NetworkInterfaceInfo> result = new ArrayList<>();
            try (var stream = Files.list(SYS_NET)) {
                stream.filter(Files::isDirectory)
                        .map(path -> path.getFileName().toString())
                        .sorted()
                        .forEach(name -> result.add(readInterface(name)));
            }
            return result;
        } catch (IOException | SecurityException e) {
            return List.of();
        }
    }

    private NetworkInterfaceInfo readInterface(String name) {
        boolean up = "up".equalsIgnoreCase(readString(SYS_NET.resolve(name).resolve("operstate"), "unknown"));
        long rx = readLong(SYS_NET.resolve(name).resolve("statistics/rx_bytes"));
        long tx = readLong(SYS_NET.resolve(name).resolve("statistics/tx_bytes"));
        List<String> addresses = readAddresses(name);
        return new NetworkInterfaceInfo(name, up, addresses, rx, tx);
    }

    private List<String> readAddresses(String name) {
        try {
            NetworkInterface networkInterface = NetworkInterface.getByName(name);
            if (networkInterface == null) return List.of();
            List<String> addresses = new ArrayList<>();
            Enumeration<java.net.InetAddress> enumeration = networkInterface.getInetAddresses();
            while (enumeration.hasMoreElements()) {
                var address = enumeration.nextElement();
                if (address instanceof Inet4Address || address instanceof Inet6Address) {
                    addresses.add(address.getHostAddress());
                }
            }
            return addresses.stream().sorted(Comparator.naturalOrder()).toList();
        } catch (IOException | SecurityException e) {
            return List.of();
        }
    }

    private static String readString(Path path, String fallback) {
        try {
            return Files.readString(path).trim();
        } catch (IOException | SecurityException e) {
            return fallback;
        }
    }

    private static long readLong(Path path) {
        try {
            return Long.parseLong(Files.readString(path).trim());
        } catch (IOException | NumberFormatException | SecurityException e) {
            return 0L;
        }
    }

    public record NetworkInterfaceInfo(
            String name,
            boolean linkUp,
            List<String> addresses,
            long rxBytes,
            long txBytes) {}
}
