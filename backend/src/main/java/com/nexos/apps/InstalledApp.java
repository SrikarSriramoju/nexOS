package com.nexos.apps;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Persisted record of an app installed via the App Store.
 * The containerId links this to the Docker container managed by DockerService.
 */
@Entity
@Table(name = "installed_apps")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InstalledApp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * App identifier from the catalog, e.g. "jellyfin".
     */
    @Column(nullable = false, length = 100)
    private String appId;

    /**
     * Display name at time of install, e.g. "Jellyfin".
     */
    @Column(nullable = false, length = 200)
    private String appName;

    /**
     * Docker container ID (12-char or full).
     */
    @Column(nullable = false, length = 64)
    private String containerId;

    /**
     * Image used, e.g. "jellyfin/jellyfin:10.10.3".
     */
    @Column(nullable = false, length = 300)
    private String image;

    /**
     * JSON snapshot of the overrides used during install (ports, volumes, env).
     */
    @Column(columnDefinition = "TEXT")
    private String config;

    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
