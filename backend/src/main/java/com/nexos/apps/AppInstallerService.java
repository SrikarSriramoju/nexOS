package com.nexos.apps;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.docker.ContainerSpec;
import com.nexos.docker.DockerException;
import com.nexos.docker.DockerOperations;
import com.nexos.docker.DockerService;
import com.nexos.files.PathSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Orchestrates the full app install lifecycle:
 *
 * <ol>
 *   <li>Resolve and validate the deployment definition</li>
 *   <li>Check architecture requirements</li>
 *   <li>Sandbox volume host paths to /DATA</li>
 *   <li>Create volume directories</li>
 *   <li>Pull the Docker image</li>
 *   <li>Create and start the container</li>
 *   <li>Persist InstalledApp</li>
 * </ol>
 *
 * On any failure after step 4, rollback removes the partially-created container
 * (but leaves directories in place for user recovery).
 */
@Service
public class AppInstallerService {

    private static final Logger log = LoggerFactory.getLogger(AppInstallerService.class);

    private final AppCatalogService catalogService;
    private final DockerOperations docker;
    private final DockerService dockerService;
    private final InstalledAppRepository installedAppRepository;
    private final PathSandbox pathSandbox;
    private final ObjectMapper objectMapper;

    /** Packages that the app catalog allow-lists for installation.
     *  Only images from these registries can be pulled.
     *  Images with no "/" default to docker.io (e.g. "nginx" → docker.io/library/nginx). */
    private static final List<String> ALLOWED_REGISTRY_PREFIXES = List.of(
            "docker.io/",
            "ghcr.io/",
            "library/"
    );

    /** Well-known public architectures. */
    private static final Map<String, String> ARCH_ALIASES = Map.of(
            "x86_64", "amd64",
            "aarch64", "arm64"
    );

    public AppInstallerService(
            AppCatalogService catalogService,
            DockerOperations docker,
            DockerService dockerService,
            InstalledAppRepository installedAppRepository,
            PathSandbox pathSandbox,
            ObjectMapper objectMapper
    ) {
        this.catalogService = catalogService;
        this.docker = docker;
        this.dockerService = dockerService;
        this.installedAppRepository = installedAppRepository;
        this.pathSandbox = pathSandbox;
        this.objectMapper = objectMapper;
    }

    /**
     * Installs an app from the catalog.
     *
     * @param appId      app identifier (e.g. "jellyfin")
     * @param overrides  optional overrides for ports, volumes, env vars
     * @return the installed app record
     * @throws AppNotFoundException  if the app is not in the catalog
     * @throws InstallFailedException if the install (including rollback) fails
     */
    @Transactional
    public InstalledApp install(String appId, InstallOverrides overrides) {
        // 1. Resolve catalog entry + deployment definition
        AppDefinition def = catalogService.getAppDefinition(appId)
                .orElseThrow(() -> new AppNotFoundException("App '" + appId + "' not found in catalog"));

        CatalogEntry entry = catalogService.getCatalogEntry(appId)
                .orElseThrow(() -> new AppNotFoundException("App '" + appId + "' not found in catalog"));

        if (!dockerService.isAvailable()) {
            throw new InstallFailedException("Docker is not available");
        }

        // 2. Validate architecture
        validateArchitecture(def);

        // 3. Validate image against allow-list
        validateImage(def.docker().image());

        // 4. Merge overrides (port numbers, volume host paths, env values)
        AppDefinition merged = mergeOverrides(def, overrides);

        // 5. Resolve and sandbox volume host paths
        List<ContainerSpec.VolumeMount> sandboxedVolumes = resolveVolumes(merged.volumes());

        // 6. Create volume directories on the host
        createVolumeDirs(sandboxedVolumes);

        // 7. Pull image
        String imageWithTag = def.docker().image() + ":" + def.docker().tag();
        docker.pullImage(imageWithTag);

        // 8. Build container spec
        ContainerSpec containerSpec = buildContainerSpec(appId, entry.name(), merged, sandboxedVolumes);

        // 9. Create + start container
        String containerId = null;
        try {
            containerId = docker.createContainer(containerSpec);
            docker.startContainer(containerId);
        } catch (DockerException e) {
            // Rollback: remove container if created
            if (containerId != null) {
                try {
                    docker.removeContainer(containerId, true);
                } catch (Exception ignored) {}
            }
            throw new InstallFailedException("Failed to create or start container for " + entry.name(), e);
        }

        // 10. Persist
        InstalledApp installed;
        try {
            String configJson = objectMapper.writeValueAsString(
                    new InstallConfig(merged.ports(), merged.volumes(), merged.env())
            );
            installed = InstalledApp.builder()
                    .appId(appId)
                    .appName(entry.name())
                    .containerId(containerId)
                    .image(imageWithTag)
                    .config(configJson)
                    .build();
            installed = installedAppRepository.save(installed);
        } catch (Exception e) {
            // Try to clean up container
            try { docker.removeContainer(containerId, true); } catch (Exception ignored) {}
            throw new InstallFailedException("Container created but failed to persist record for " + entry.name(), e);
        }

        log.info("[AppInstaller] Installed {} (container={})", entry.name(), containerId);
        return installed;
    }

    /**
     * Uninstalls an app.
     *
     * @param appId   the app id from the catalog
     * @param removeVolumes if true, also removes the app's volume directories
     */
    @Transactional
    public void uninstall(String appId, boolean removeVolumes) {
        List<InstalledApp> installed = installedAppRepository.findAll().stream()
                .filter(a -> a.getAppId().equals(appId))
                .toList();

        if (installed.isEmpty()) {
            throw new AppNotFoundException("App '" + appId + "' is not installed");
        }

        // Uninstall all instances of this app
        for (InstalledApp app : installed) {
            uninstallInstance(app, removeVolumes);
        }
    }

    /**
     * Uninstalls a specific installed app instance by its database id.
     */
    @Transactional
    public void uninstallById(Long id, boolean removeVolumes) {
        InstalledApp app = installedAppRepository.findById(id)
                .orElseThrow(() -> new AppNotFoundException("Installed app not found"));
        uninstallInstance(app, removeVolumes);
    }

    private void uninstallInstance(InstalledApp app, boolean removeVolumes) {
        try {
            docker.removeContainer(app.getContainerId(), true);
        } catch (DockerException e) {
            log.warn("[AppInstaller] Failed to remove container {}: {}", app.getContainerId(), e.getMessage());
        }

        if (removeVolumes && app.getConfig() != null) {
            try {
                InstallConfig config = objectMapper.readValue(app.getConfig(), InstallConfig.class);
                for (var vol : config.volumes()) {
                    try {
                        Path hostPath = pathSandbox.resolve(vol.suggestedHostPath());
                        Files.deleteIfExists(hostPath);
                        // Try to delete parent if empty
                        Path parent = hostPath.getParent();
                        if (parent != null && Files.isDirectory(parent) && isDirectoryEmpty(parent)) {
                            Files.delete(parent);
                        }
                    } catch (Exception e) {
                        log.warn("[AppInstaller] Could not remove volume dir {}: {}", vol.suggestedHostPath(), e.getMessage());
                    }
                }
            } catch (Exception e) {
                log.warn("[AppInstaller] Could not parse config for {} to clean volumes: {}", app.getAppId(), e.getMessage());
            }
        }

        installedAppRepository.delete(app);
        log.info("[AppInstaller] Uninstalled {} (was container={})", app.getAppName(), app.getContainerId());
    }

    private boolean isDirectoryEmpty(Path dir) {
        try (var s = Files.list(dir)) {
            return s.findFirst().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    private void validateArchitecture(AppDefinition def) {
        if (def.requirements() == null || def.requirements().architectures() == null) return;

        String hostArch = getHostArchitecture();
        List<String> allowed = def.requirements().architectures().stream()
                .map(a -> ARCH_ALIASES.getOrDefault(a, a))
                .toList();

        if (!allowed.contains(hostArch)) {
            throw new InstallFailedException(
                    "App '" + def.id() + "' requires architecture(s) " + allowed +
                    " but this server is running " + hostArch
            );
        }
    }

    private String getHostArchitecture() {
        String uname = System.getProperty("os.arch");
        return ARCH_ALIASES.getOrDefault(uname, uname);
    }

    private void validateImage(String image) {
        // Allow images with no slash (defaults to docker.io/library/).
        // For images with a slash, the first segment is the registry hostname.
        if (image.contains("/")) {
            String firstSegment = image.substring(0, image.indexOf('/'));
            // If the first segment contains a dot or colon it's a registry hostname.
            // Otherwise it's a Docker Hub user/org (e.g. "jellyfin/jellyfin"), which we allow.
            boolean isRegistry = firstSegment.contains(".") || firstSegment.contains(":");
            if (isRegistry) {
                boolean allowed = ALLOWED_REGISTRY_PREFIXES.stream()
                        .anyMatch(p -> firstSegment.equals(p.replace("/", "")));
                if (!allowed) {
                    throw new InstallFailedException(
                            "Image '" + image + "' uses an untrusted registry. " +
                            "Allowed: docker.io, ghcr.io. Contact the NexOS maintainers to add a registry."
                    );
                }
            }
        }
    }

    private AppDefinition mergeOverrides(AppDefinition def, InstallOverrides overrides) {
        if (overrides == null) return def;

        // Merge ports: override only the hostPort for matching container ports
        List<AppDefinition.PortMapping> mergedPorts = new ArrayList<>();
        for (var p : def.ports()) {
            int hostPort = overrides.portOverrides() != null
                    ? overrides.portOverrides().getOrDefault(p.container(), p.suggestedHost())
                    : p.suggestedHost();
            mergedPorts.add(new AppDefinition.PortMapping(p.container(), p.protocol(), hostPort));
        }

        // Merge volumes: override host path for matching names
        List<AppDefinition.VolumeMapping> mergedVols = new ArrayList<>();
        for (var v : def.volumes()) {
            String hostPath = overrides.volumeOverrides() != null
                    ? overrides.volumeOverrides().getOrDefault(v.name(), v.suggestedHostPath())
                    : v.suggestedHostPath();
            mergedVols.add(new AppDefinition.VolumeMapping(v.name(), v.containerPath(), hostPath));
        }

        // Merge env: override values for matching keys
        List<AppDefinition.EnvVar> mergedEnv = new ArrayList<>();
        for (var e : def.env()) {
            String value = overrides.envOverrides() != null
                    ? overrides.envOverrides().getOrDefault(e.key(), e.defaultValue())
                    : e.defaultValue();
            mergedEnv.add(new AppDefinition.EnvVar(e.key(), value, e.editable()));
        }

        return new AppDefinition(
                def.id(),
                def.docker(),
                mergedPorts,
                mergedVols,
                mergedEnv,
                def.requirements(),
                def.privileged()
        );
    }

    private List<ContainerSpec.VolumeMount> resolveVolumes(List<AppDefinition.VolumeMapping> volumes) {
        return volumes.stream().map(v -> {
            // sandboxed host path must be inside /DATA
            Path sandboxed = pathSandbox.resolve(v.suggestedHostPath());
            return new ContainerSpec.VolumeMount(v.containerPath(), sandboxed.toString(), false);
        }).collect(Collectors.toList());
    }

    private void createVolumeDirs(List<ContainerSpec.VolumeMount> volumes) {
        for (var v : volumes) {
            try {
                Path dir = Path.of(v.hostPath());
                Files.createDirectories(dir);
                log.debug("[AppInstaller] Ensured volume dir: {}", dir);
            } catch (IOException e) {
                throw new InstallFailedException("Failed to create volume directory: " + v.hostPath(), e);
            }
        }
    }

    private ContainerSpec buildContainerSpec(
            String appId,
            String appName,
            AppDefinition def,
            List<ContainerSpec.VolumeMount> volumes
    ) {
        String containerName = "nexos-" + appId + "-" + System.currentTimeMillis();

        // Convert ports
        List<ContainerSpec.PortMapping> ports = def.ports().stream().map(p ->
                new ContainerSpec.PortMapping(p.container(), p.suggestedHost(),
                        p.protocol() != null ? p.protocol() : "tcp")
        ).collect(Collectors.toList());

        // Convert env
        List<String> env = def.env().stream().map(e ->
                e.key() + "=" + e.defaultValue()
        ).collect(Collectors.toList());

        // Labels
        Map<String, String> labels = Map.of(
                "nexos.managed", "true",
                "nexos.appId", appId,
                "nexos.appName", appName
        );

        return new ContainerSpec(
                containerName,
                def.docker().image() + ":" + def.docker().tag(),
                ports,
                volumes,
                env,
                labels,
                def.privileged(),
                "unless-stopped"
        );
    }

    // ── Inner records ─────────────────────────────────────────────────────────

    public record InstallOverrides(
            Map<Integer, Integer> portOverrides,
            Map<String, String> volumeOverrides,
            Map<String, String> envOverrides
    ) {}

    private record InstallConfig(
            List<AppDefinition.PortMapping> ports,
            List<AppDefinition.VolumeMapping> volumes,
            List<AppDefinition.EnvVar> env
    ) {}
}
