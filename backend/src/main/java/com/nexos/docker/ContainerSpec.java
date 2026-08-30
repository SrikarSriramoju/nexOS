package com.nexos.docker;

import java.util.List;
import java.util.Map;

/**
 * Spec for creating a container — built by AppInstallerService from an AppDefinition,
 * then passed to DockerOperations.createContainer.
 */
public record ContainerSpec(
        String name,
        String image,
        List<PortMapping> ports,
        List<VolumeMount> volumes,
        List<String> env,
        Map<String, String> labels,
        boolean privileged,
        String restartPolicy
) {
    public record PortMapping(int containerPort, int hostPort, String protocol) {}
    public record VolumeMount(String containerPath, String hostPath, boolean readOnly) {}
}
