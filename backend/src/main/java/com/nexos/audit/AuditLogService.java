package com.nexos.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Append-only audit writer for security-sensitive operations.
 *
 * <p>The audit file is deliberately kept outside the normal visible file
 * listing in a hidden application-owned directory. It is not exposed through
 * FileService, so a file-manager user cannot edit or delete the audit trail
 * through the normal API.
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE
    );
    private static final Set<PosixFilePermission> FILE_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE
    );

    private final Path auditFile;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    public AuditLogService(String filesystemRoot) {
        this(filesystemRoot, "");
    }

    @Autowired
    public AuditLogService(
            @Value("${nexos.filesystem.root:/DATA}") String filesystemRoot,
            @Value("${nexos.audit.file:}") String configuredAuditFile) {
        this.auditFile = configuredAuditFile == null || configuredAuditFile.isBlank()
                ? Path.of(filesystemRoot).toAbsolutePath().normalize().resolve(".nexos-audit").resolve("audit.log")
                : Path.of(configuredAuditFile).toAbsolutePath().normalize();
    }

    /**
     * Write one JSON object followed by a newline. Audit failures never fail
     * the user-facing filesystem operation; they are reported to SLF4J.
     */
    public synchronized void record(
            Long userId,
            String sourceIp,
            String action,
            String target,
            String result,
            Map<String, Object> metadata) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("timestamp", Instant.now().toString());
        event.put("userId", userId);
        event.put("action", action);
        event.put("target", target);
        event.put("result", result);
        event.put("sourceIp", sourceIp);
        if (metadata != null && !metadata.isEmpty()) {
            event.put("metadata", metadata);
        }

        try {
            Path directory = auditFile.getParent();
            Files.createDirectories(directory);
            setPermissions(directory, DIRECTORY_PERMISSIONS);

            String line = objectMapper.writeValueAsString(event) + System.lineSeparator();
            Files.writeString(
                    auditFile,
                    line,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND,
                    java.nio.file.StandardOpenOption.WRITE
            );
            setPermissions(auditFile, FILE_PERMISSIONS);
        } catch (IOException | RuntimeException ex) {
            log.error("Failed to write audit event action={} target={}: {}",
                    action, target, ex.getMessage());
        }
    }

    public Path getAuditFile() {
        return auditFile;
    }

    private void setPermissions(Path path, Set<PosixFilePermission> permissions) {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Non-POSIX filesystems are allowed; deployment permissions remain
            // the responsibility of the host/container configuration.
        }
    }
}
