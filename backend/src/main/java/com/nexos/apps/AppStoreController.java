package com.nexos.apps;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API for the App Store.
 *
 * All endpoints require authentication (enforced by SecurityConfig).
 */
@RestController
@RequestMapping("/api/apps")
public class AppStoreController {

    private final AppCatalogService catalogService;
    private final AppInstallerService installerService;
    private final InstalledAppRepository installedAppRepository;

    public AppStoreController(
            AppCatalogService catalogService,
            AppInstallerService installerService,
            InstalledAppRepository installedAppRepository
    ) {
        this.catalogService = catalogService;
        this.installerService = installerService;
        this.installedAppRepository = installedAppRepository;
    }

    /**
     * Returns the full app catalog (cached, from remote registry or bundled fallback).
     */
    @GetMapping
    public ResponseEntity<List<CatalogEntry>> getCatalog() {
        return ResponseEntity.ok(catalogService.getCatalog());
    }

    /**
     * Returns a single catalog entry with its deployment definition.
     */
    @GetMapping("/{id}")
    public ResponseEntity<?> getApp(@PathVariable String id) {
        return catalogService.getCatalogEntry(id)
                .map(entry -> {
                    AppDefinition def = catalogService.getAppDefinition(id).orElse(null);
                    return ResponseEntity.ok(new AppDetail(entry, def));
                })
                .orElseThrow(() -> new AppNotFoundException("App '" + id + "' not found"));
    }

    /**
     * Forces a catalog refresh (admin use).
     */
    @PostMapping("/refresh")
    public ResponseEntity<Map<String, Object>> refreshCatalog() {
        catalogService.refresh();
        return ResponseEntity.ok(Map.of(
                "status", "ok",
                "count", catalogService.getCatalog().size()
        ));
    }

    /**
     * Lists all installed apps.
     */
    @GetMapping("/installed")
    public ResponseEntity<List<InstalledAppDto>> getInstalledApps() {
        return ResponseEntity.ok(
                installedAppRepository.findAllByOrderByCreatedAtDesc().stream()
                        .map(this::toDto)
                        .toList()
        );
    }

    /**
     * Installs an app from the catalog.
     *
     * Body: { "appId": "jellyfin", "overrides": { "portOverrides": { "8096": 9096 }, ... } }
     */
    @PostMapping("/install")
    public ResponseEntity<InstallResultDto> install(@RequestBody InstallRequest request) {
        if (request.appId() == null || request.appId().isBlank()) {
            throw new IllegalArgumentException("appId is required");
        }
        AppInstallerService.InstallOverrides overrides = null;
        if (request.overrides() != null) {
            overrides = new AppInstallerService.InstallOverrides(
                    request.overrides().portOverrides(),
                    request.overrides().volumeOverrides(),
                    request.overrides().envOverrides()
            );
        }
        InstalledApp installed = installerService.install(request.appId(), overrides);
        return ResponseEntity.status(HttpStatus.CREATED).body(new InstallResultDto(
                installed.getId(),
                installed.getAppId(),
                installed.getAppName(),
                installed.getContainerId(),
                "running"
        ));
    }

    /**
     * Uninstalls an installed app instance by its database id.
     *
     * @param id  the InstalledApp database id
     * @param removeVolumes  if true, also removes the app's data directories
     */
    @PostMapping("/installed/{id}/uninstall")
    public ResponseEntity<Map<String, Object>> uninstall(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean removeVolumes
    ) {
        installerService.uninstallById(id, removeVolumes);
        return ResponseEntity.ok(Map.of(
                "status", "ok",
                "id", id
        ));
    }

    // ── DTOs ────────────────────────────────────────────────────────────────

    private InstalledAppDto toDto(InstalledApp a) {
        return new InstalledAppDto(
                a.getId(),
                a.getAppId(),
                a.getAppName(),
                a.getContainerId(),
                a.getImage(),
                a.getCreatedAt(),
                a.getConfig()
        );
    }

    // Request/response records

    public record InstallRequest(
            String appId,
            InstallOverridesDto overrides
    ) {}

    public record InstallOverridesDto(
            java.util.Map<Integer, Integer> portOverrides,
            java.util.Map<String, String> volumeOverrides,
            java.util.Map<String, String> envOverrides
    ) {}

    public record InstallResultDto(
            Long id,
            String appId,
            String appName,
            String containerId,
            String state
    ) {}

    public record InstalledAppDto(
            Long id,
            String appId,
            String appName,
            String containerId,
            String image,
            java.time.Instant createdAt,
            String config
    ) {}

    public record AppDetail(CatalogEntry entry, AppDefinition definition) {}
}
