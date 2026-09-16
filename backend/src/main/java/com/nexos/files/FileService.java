package com.nexos.files;

import com.nexos.audit.AuditLogService;
import com.nexos.files.dto.FileInfo;
import com.nexos.files.exception.FileNotFoundException;
import com.nexos.files.exception.FileTooLargeException;
import com.nexos.files.exception.FileTypeNotAllowedException;
import com.nexos.files.exception.HiddenFileAccessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Sandboxed file operations for the NexOS file manager.
 *
 * <p>Every user-controlled path passes through PathSandbox. Hidden paths and
 * risky uploads are rejected consistently, uploads are size-limited, and file
 * operations are written to the append-only audit trail.
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);
    private static final Set<String> DEFAULT_BLOCKED_EXTENSIONS = Set.of(
            "exe", "dll", "bat", "cmd", "sh", "bash", "py", "pl", "rb",
            "msi", "scr", "pif", "com", "vbs", "ps1", "so", "dylib", "app"
    );
    private static final long DEFAULT_MAX_UPLOAD_BYTES = 100L * 1024 * 1024;

    private final PathSandbox sandbox;
    private final AuditLogService auditLogService;
    private final long maxUploadBytes;
    private final Set<String> allowedExtensions;

    /** Compatibility constructor retained for existing unit tests. */
    public FileService(PathSandbox sandbox) {
        this(sandbox, null, DEFAULT_MAX_UPLOAD_BYTES, "");
    }

    @Autowired
    public FileService(
            PathSandbox sandbox,
            AuditLogService auditLogService,
            @Value("${nexos.filesystem.max-upload-size-mb:100}") long maxUploadSizeMb,
            @Value("${nexos.filesystem.allowed-extensions:}") String allowedExtensions) {
        this.sandbox = sandbox;
        this.auditLogService = auditLogService;
        this.maxUploadBytes = Math.multiplyExact(Math.max(1, maxUploadSizeMb), 1024L * 1024L);
        this.allowedExtensions = parseExtensions(allowedExtensions);

        try {
            Files.createDirectories(Path.of(sandbox.getRootPath()));
        } catch (IOException e) {
            log.warn("Could not create sandbox root: {}", e.getMessage());
        }
    }

    // ── List ─────────────────────────────────────────────────────────────────

    public List<FileInfo> list(String relativePath) {
        Path root = Path.of(sandbox.getRootPath());
        Path dir;
        if (relativePath == null || relativePath.isBlank()) {
            dir = root;
        } else {
            rejectHiddenPath(relativePath);
            dir = sandbox.resolve(relativePath);
            if (Files.notExists(dir)) {
                throw new FileNotFoundException("Path not found: " + relativePath);
            }
            if (!Files.isDirectory(dir)) {
                throw new IllegalArgumentException("Not a directory: " + relativePath);
            }
            sandbox.validateForOperation(dir);
        }

        try (Stream<Path> stream = Files.list(dir)) {
            return stream
                    .filter(p -> !isHiddenName(p.getFileName().toString()))
                    .sorted(Comparator
                            .comparing((Path p) -> !Files.isDirectory(p))
                            .thenComparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .map(p -> FileInfo.from(root, p))
                    .toList();
        } catch (IOException e) {
            log.error("Failed to list directory: {}", e.getMessage());
            throw new RuntimeException("Failed to list directory", e);
        }
    }

    // ── Create directory ─────────────────────────────────────────────────────

    public FileInfo createDirectory(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IllegalArgumentException("Directory name must not be empty");
        }
        rejectHiddenPath(relativePath);
        Path dir = sandbox.resolve(relativePath);
        sandbox.validateForOperation(dir);

        try {
            Files.createDirectories(dir);
            log.info("[FileService] Created directory: {}", relativeTarget(dir));
            audit(null, null, "FILE_CREATE_DIR", relativeTarget(dir), null);
            return FileInfo.from(Path.of(sandbox.getRootPath()), dir);
        } catch (IOException e) {
            log.error("Failed to create directory: {}", e.getMessage());
            throw new RuntimeException("Failed to create directory", e);
        }
    }

    public FileInfo createDirectory(String relativePath, Long userId, String sourceIp) {
        FileInfo result = createDirectory(relativePath);
        audit(userId, sourceIp, "FILE_CREATE_DIR", result.relativePath(), null);
        return result;
    }

    // ── Upload ────────────────────────────────────────────────────────────────

    public FileInfo upload(String relativePath, MultipartFile file) {
        return uploadInternal(relativePath, file, null, null);
    }

    public FileInfo upload(String relativePath, MultipartFile file, Long userId, String sourceIp) {
        return uploadInternal(relativePath, file, userId, sourceIp);
    }

    private FileInfo uploadInternal(String relativePath, MultipartFile file, Long userId, String sourceIp) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File must not be empty");
        }
        if (file.getSize() > maxUploadBytes) {
            throw new FileTooLargeException(file.getSize(), maxUploadBytes);
        }

        String filename = sanitizeFilename(file.getOriginalFilename());
        rejectHiddenPath(filename);
        validateExtension(filename);

        Path targetDir = (relativePath == null || relativePath.isBlank())
                ? Path.of(sandbox.getRootPath())
                : sandbox.resolve(relativePath);
        rejectHiddenPath(relativePath);
        sandbox.validateForOperation(targetDir);
        Path targetFile = targetDir.resolve(filename).normalize();
        sandbox.validateForOperation(targetFile);

        try (InputStream in = file.getInputStream()) {
            Files.copy(in, targetFile, StandardCopyOption.REPLACE_EXISTING);
            log.info("[FileService] Uploaded {}", relativeTarget(targetFile));
            audit(userId, sourceIp, "FILE_UPLOAD", relativeTarget(targetFile),
                    Map.of("size", file.getSize()));
            return FileInfo.from(Path.of(sandbox.getRootPath()), targetFile);
        } catch (IOException e) {
            log.error("Failed to upload {}: {}", filename, e.getMessage());
            throw new RuntimeException("Failed to save file: " + filename, e);
        }
    }

    // ── Download / read ──────────────────────────────────────────────────────

    public Resource download(String relativePath) {
        return downloadInternal(relativePath, null, null);
    }

    public Resource download(String relativePath, Long userId, String sourceIp) {
        return downloadInternal(relativePath, userId, sourceIp);
    }

    private Resource downloadInternal(String relativePath, Long userId, String sourceIp) {
        rejectHiddenPath(relativePath);
        Path file = sandbox.resolve(relativePath);
        sandbox.validateForOperation(file);

        if (Files.isDirectory(file)) {
            throw new IllegalArgumentException("Cannot download a directory");
        }
        if (!Files.exists(file)) {
            throw new FileNotFoundException("File not found: " + relativePath);
        }

        try {
            Resource resource = new UrlResource(file.toUri());
            audit(userId, sourceIp, "FILE_DOWNLOAD", relativeTarget(file),
                    Map.of("size", Files.size(file)));
            return resource;
        } catch (IOException e) {
            throw new RuntimeException("Failed to open file", e);
        }
    }

    // ── Rename ───────────────────────────────────────────────────────────────

    public FileInfo rename(String from, String to) {
        return renameInternal(from, to, null, null);
    }

    public FileInfo rename(String from, String to, Long userId, String sourceIp) {
        return renameInternal(from, to, userId, sourceIp);
    }

    private FileInfo renameInternal(String from, String to, Long userId, String sourceIp) {
        if (from == null || from.isBlank() || to == null || to.isBlank()) {
            throw new IllegalArgumentException("Source and destination must not be empty");
        }
        if (from.equals(to)) {
            throw new IllegalArgumentException("Source and destination must be different");
        }
        rejectHiddenPath(from);
        rejectHiddenPath(to);

        Path src = sandbox.resolve(from);
        Path dst = sandbox.resolve(to);
        sandbox.validateForOperation(src);
        sandbox.validateForOperation(dst);

        if (!Files.exists(src)) {
            throw new FileNotFoundException("Source not found: " + from);
        }

        try {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
            log.info("[FileService] Renamed {} -> {}", relativeTarget(src), relativeTarget(dst));
            audit(userId, sourceIp, "FILE_RENAME", relativeTarget(dst),
                    Map.of("from", relativeTarget(src)));
            return FileInfo.from(Path.of(sandbox.getRootPath()), dst);
        } catch (IOException e) {
            log.error("Failed to rename: {}", e.getMessage());
            throw new RuntimeException("Failed to rename file", e);
        }
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    public void delete(String relativePath, boolean recursive) {
        deleteInternal(relativePath, recursive, null, null);
    }

    public void delete(String relativePath, boolean recursive, Long userId, String sourceIp) {
        deleteInternal(relativePath, recursive, userId, sourceIp);
    }

    private void deleteInternal(String relativePath, boolean recursive, Long userId, String sourceIp) {
        rejectHiddenPath(relativePath);
        Path target = sandbox.resolve(relativePath);
        sandbox.validateForOperation(target);

        if (!Files.exists(target)) {
            throw new FileNotFoundException("Not found: " + relativePath);
        }

        try {
            if (Files.isDirectory(target)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(target)) {
                    boolean hasEntries = ds.iterator().hasNext();
                    if (hasEntries && !recursive) {
                        throw new IllegalArgumentException(
                                "Directory is not empty. Use recursive=true to delete it.");
                    }
                }
                if (recursive) {
                    deleteRecursively(target);
                } else {
                    Files.delete(target);
                }
            } else {
                Files.delete(target);
            }
            log.info("[FileService] Deleted {} (recursive={})", relativeTarget(target), recursive);
            audit(userId, sourceIp, "FILE_DELETE", relativeTarget(target),
                    Map.of("recursive", recursive));
        } catch (IOException e) {
            log.error("Failed to delete: {}", e.getMessage());
            throw new RuntimeException("Failed to delete", e);
        }
    }

    // ── Stats ────────────────────────────────────────────────────────────────

    public StorageStats storageStats() {
        try {
            Path root = Path.of(sandbox.getRootPath());
            java.nio.file.FileStore store = Files.getFileStore(root);
            long total = store.getTotalSpace();
            long free = store.getUnallocatedSpace();
            return new StorageStats(total, total - free);
        } catch (IOException e) {
            log.warn("Could not read storage stats: {}", e.getMessage());
            return new StorageStats(-1, -1);
        }
    }

    public record StorageStats(long totalBytes, long usedBytes) {}

    // ── Security helpers ─────────────────────────────────────────────────────

    private void rejectHiddenPath(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        for (String segment : path.replace('\\', '/').split("/")) {
            if (isHiddenName(segment)) {
                throw new HiddenFileAccessException();
            }
        }
    }

    private boolean isHiddenName(String name) {
        return name != null && !name.isEmpty() && name.startsWith(".");
    }

    private void validateExtension(String filename) {
        String extension = extensionOf(filename);
        if (!allowedExtensions.isEmpty()) {
            if (extension.isEmpty() || !allowedExtensions.contains(extension)) {
                throw new FileTypeNotAllowedException(extension.isEmpty() ? "(none)" : "." + extension);
            }
            return;
        }
        if (DEFAULT_BLOCKED_EXTENSIONS.contains(extension)) {
            throw new FileTypeNotAllowedException("." + extension);
        }
    }

    private String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot <= 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private Set<String> parseExtensions(String configured) {
        if (configured == null || configured.isBlank()) {
            return Set.of();
        }
        return java.util.Arrays.stream(configured.split(","))
                .map(String::trim)
                .map(s -> s.startsWith(".") ? s.substring(1) : s)
                .map(s -> s.toLowerCase(Locale.ROOT))
                .filter(s -> !s.isBlank())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private String sanitizeFilename(String original) {
        if (original == null) original = "upload";
        String name = original;
        int lastSlash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (lastSlash >= 0) name = name.substring(lastSlash + 1);
        if (name.isBlank()) name = "upload";
        return name.replaceAll("[/\\\\]", "_");
    }

    private String relativeTarget(Path path) {
        Path root = Path.of(sandbox.getRootPath()).toAbsolutePath().normalize();
        Path normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(root)) {
            return "<invalid>";
        }
        String value = root.relativize(normalized).toString().replace('\\', '/');
        return value.isEmpty() ? "." : value;
    }

    private void deleteRecursively(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException e) {
                    throw new FileDeleteRuntimeException(e);
                }
            });
        } catch (FileDeleteRuntimeException e) {
            throw e.cause;
        }
    }

    private void audit(Long userId, String sourceIp, String action, String target,
                       Map<String, Object> metadata) {
        if (auditLogService != null) {
            auditLogService.record(userId, sourceIp, action, target, "success",
                    metadata == null ? new LinkedHashMap<>() : metadata);
        }
    }

    private static class FileDeleteRuntimeException extends RuntimeException {
        private final IOException cause;
        private FileDeleteRuntimeException(IOException cause) { this.cause = cause; }
    }
}
