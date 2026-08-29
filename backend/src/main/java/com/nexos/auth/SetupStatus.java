package com.nexos.auth;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "setup_status")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SetupStatus {
    @Id
    private Long id = 1L;

    private boolean initialized = false;

    @Column(name = "server_name")
    private String serverName;

    @Column(name = "filesystem_root")
    private String filesystemRoot = "/DATA";

    @Column(name = "initialized_at")
    private Instant initializedAt;

    public static SetupStatus notInitialized() {
        return SetupStatus.builder().initialized(false).filesystemRoot("/DATA").build();
    }

    public SetupStatus initialized(String serverName, String filesystemRoot) {
        return SetupStatus.builder()
                .id(1L)
                .initialized(true)
                .serverName(serverName)
                .filesystemRoot(filesystemRoot)
                .initializedAt(Instant.now())
                .build();
    }

    public boolean isInitialized() {
        return initialized;
    }

    public String getFilesystemRoot() {
        return filesystemRoot;
    }
}