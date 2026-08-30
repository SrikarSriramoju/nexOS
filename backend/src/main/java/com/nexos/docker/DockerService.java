package com.nexos.docker;

import com.github.dockerjava.api.model.Container;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Orchestrates Docker container lifecycle operations.
 *
 * All methods throw {@link DockerException} if Docker is unavailable or unreachable.
 * The controller handles the 503 / friendly-message case via {@link #isAvailable()}.
 */
@Service
public class DockerService {

    private final DockerOperations ops;

    public DockerService(DockerOperations ops) {
        this.ops = ops;
    }

    /** True if Docker Engine is currently reachable. Re-checks on each call so the
     *  available status is accurate even if group membership changes at runtime. */
    public boolean isAvailable() {
        return ops.ping();
    }

    public List<ContainerDto> listContainers(boolean all) {
        return ops.listContainers(all).stream()
                .map(this::toDto)
                .toList();
    }

    public List<ContainerDto> listContainers() {
        return listContainers(false);
    }

    public void startContainer(String id) {
        ops.startContainer(id);
    }

    public void stopContainer(String id, int timeoutSeconds) {
        ops.stopContainer(id, timeoutSeconds);
    }

    public void stopContainer(String id) {
        stopContainer(id, 10);
    }

    public void restartContainer(String id) {
        ops.restartContainer(id);
    }

    public String getContainerLogs(String id, int tail) {
        return ops.getContainerLogs(id, tail);
    }

    public String getContainerLogs(String id) {
        return getContainerLogs(id, 100);
    }

    // ── Internal ─────────────────────────────────────────────────────────────

    private ContainerDto toDto(Container c) {
        List<String> names = c.getNames() == null
                ? List.of()
                : java.util.Arrays.stream(c.getNames())
                        .map(n -> n.startsWith("/") ? n.substring(1) : n)
                        .toList();

        List<String> ports = Optional.ofNullable(c.getPorts())
                .map(pa -> java.util.Arrays.stream(pa)
                        .filter(p -> p.getPublicPort() != null && p.getPublicPort() > 0)
                        .map(p -> (p.getIp() != null ? p.getIp() : "0.0.0.0")
                                + ":" + p.getPublicPort()
                                + "->" + p.getPrivatePort()
                                + "/" + (p.getType() != null ? p.getType() : "tcp"))
                        .toList())
                .orElse(List.of());

        return new ContainerDto(
                c.getId(),
                names,
                c.getImage(),
                c.getStatus(),
                c.getState(),
                c.getCreated(),
                ports
        );
    }
}
