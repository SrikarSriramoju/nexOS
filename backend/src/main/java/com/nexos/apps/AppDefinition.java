package com.nexos.apps;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * The full deployment definition for an app — used by AppInstallerService to
 * create the container. Loaded from the app's app.json in the registry (or
 * bundled fallback).
 *
 * <p>Schema source: architectures/05-docker-integration-architecture.md §3.2
 *
 * @param id         matches CatalogEntry.id
 * @param docker     image + tag
 * @param ports      default port mappings
 * @param volumes    default volume mounts
 * @param env        default / editable env vars
 * @param requirements hardware/architecture requirements
 * @param privileged whether this app needs elevated access
 */
public record AppDefinition(
        String id,
        Docker docker,
        List<PortMapping> ports,
        List<VolumeMapping> volumes,
        List<EnvVar> env,
        Requirements requirements,
        boolean privileged
) {

    public record Docker(String image, String tag) {}

    public record PortMapping(int container, String protocol, int suggestedHost) {}

    public record VolumeMapping(
            String name,
            String containerPath,
            String suggestedHostPath
    ) {}

    public record EnvVar(
            String key,
            @JsonProperty("default") String defaultValue,
            boolean editable
    ) {}

    public record Requirements(
            List<String> architectures,
            Integer minRamMb
    ) {}
}
