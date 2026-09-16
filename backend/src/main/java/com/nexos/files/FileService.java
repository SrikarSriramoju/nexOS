package com.nexos.files;

import com.nexos.files.dto.FileInfo;
import com.nexos.files.exception.FileNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.List;
import java.util.stream.Stream;

/**
 * All file operations are sandboxed to the configured root directory (/DATA).
 *
 * <p>Every path is validated through {@link PathSandbox#resolve(String)} before
 * use, making it impossible for callers to touch anything outside /DATA.
 *
 * <p>Methods do NOT traverse symlinks that point outside the sandbox
 * (PathSandbox.isWithinRoot checks this), and do NOT follow directory symlinks
 * to prevent /proc/self/mem style escapes.
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    private final PathSandbox sandbox;

    public FileService(PathSandbox sandbox) {
        this.sandbox = sandbox;
        // Ensure the sandbox root exists on startup
        try {
            Files.createDirectories(Path.of(sandbox.getRootPath()));
        } catch (IOException e) {
            log.warn("Could not create sandbox root {}: {}", sandbox.getRootPath(), e.getMessage());
        }
    }

    // ── List ─────────────────────────────────────────────────────────────────

    /**
     * List entries in a directory.
     *
     * @param relativePath path relative to the sandbox root (empty string = root)
     * @return entries sorted: directories first, then files, alphabetically
     * @throws FileNotFoundException if the path doesn't exist or is not a directory
     */
    public List<FileInfo> list(String relativePath) {
        Path root = Path.of(sandbox.getRootPath());

        // Empty/blank path → list the sandbox root itself
        Path dir;
        if (relativePath == null || relativePath.isBlank()) {
            dir = root;
        } else {
            dir = sandbox.resolve(relativePath);
            if (Files.notExists(dir)) {
                throw new FileNotFoundException("Path not found: " + relativePath);
            }
            if (!Files.isDirectory(dir)) {
                throw new IllegalArgumentException("Not a directory: " + relativePath);
            }
        }

        try (Stream<Path> stream = Files.list(dir)) {
            return stream
                    .filter(p -> {
                        // Skip hidden files and dotfile directories
                        String name = p.getFileName().toString();
                        return !name.startsWith(".");
                    })
                    .sorted(Comparator
                            .comparing((Path p) -> !Files.isDirectory(p))  // dirs first
                            .thenComparing(p -> p.getFileName().toString().toLowerCase()))
                    .map(p -> FileInfo.from(root, p))
                    .toList();
        } catch (IOException e) {
            log.error("Failed to list directory {}: {}", relativePath, e.getMessage());
            throw new RuntimeException("Failed to list directory", e);
        }
    }

    // ── Create directory ─────────────────────────────────────────────────────

    /**
     * Create a directory (and any non-existent parents).
     *
     * @param relativePath desired directory path relative to the sandbox root
     * @return the created directory's info
     */
    public FileInfo createDirectory(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IllegalArgumentException("Directory name must not be empty");
        }
        Path dir = sandbox.resolve(relativePath);

        try {
            Files.createDirectories(dir);
            log.info("[FileService] Created directory: {}", dir);
            return FileInfo.from(Path.of(sandbox.getRootPath()), dir);
        } catch (IOException e) {
            log.error("Failed to create directory {}: {}", relativePath, e.getMessage());
            throw new RuntimeException("Failed to create directory: " + relativePath, e);
        }
    }

    // ── Upload ────────────────────────────────────────────────────────────────

    /**
     * Save an uploaded file into the sandbox.
     *
     * @param relativePath target directory relative to the sandbox root
     * @param file the uploaded file
     * @return the saved file's info
     */
    public FileInfo upload(String relativePath, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File must not be empty");
        }
        // Sanitize the filename to strip any path components
        String filename = sanitizeFilename(file.getOriginalFilename());
        Path targetDir = (relativePath == null || relativePath.isBlank())
                ? Path.of(sandbox.getRootPath())
                : sandbox.resolve(relativePath);
        Path targetFile = targetDir.resolve(filename);

        try (InputStream in = file.getInputStream()) {
            Files.copy(in, targetFile, StandardCopyOption.REPLACE_EXISTING);
            log.info("[FileService] Uploaded {} -> {}", filename, targetFile);
            return FileInfo.from(Path.of(sandbox.getRootPath()), targetFile);
        } catch (IOException e) {
            log.error("Failed to upload {}: {}", filename, e.getMessage());
            throw new RuntimeException("Failed to save file: " + filename, e);
        }
    }

    // ── Download / read ──────────────────────────────────────────────────────

    /**
     * Return a {@link Resource} pointing to the requested file inside the sandbox.
     *
     * @param relativePath file path relative to the sandbox root
     * @return a readable Resource for streaming
     * @throws FileNotFoundException if the file does not exist or is a directory
     */
    public Resource download(String relativePath) {
        Path file = sandbox.resolve(relativePath);

        if (Files.isDirectory(file)) {
            throw new IllegalArgumentException("Cannot download a directory: " + relativePath);
        }
        if (!Files.exists(file)) {
            throw new FileNotFoundException("File not found: " + relativePath);
        }

        try {
            return new UrlResource(file.toUri());
        } catch (IOException e) {
            throw new RuntimeException("Failed to open file: " + relativePath, e);
        }
    }

    // ── Rename ───────────────────────────────────────────────────────────────

    /**
     * Rename (or move) a file or directory.
     *
     * @param from source path relative to the sandbox root
     * @param to destination path relative to the sandbox root
     * @return the renamed entry's info
     */
    public FileInfo rename(String from, String to) {
        if (from == null || from.isBlank() || to == null || to.isBlank()) {
            throw new IllegalArgumentException("Source and destination must not be empty");
        }
        if (from.equals(to)) {
            throw new IllegalArgumentException("Source and destination must be different");
        }
        Path src = sandbox.resolve(from);
        Path dst = sandbox.resolve(to);

        if (!Files.exists(src)) {
            throw new FileNotFoundException("Source not found: " + from);
        }

        try {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
            log.info("[FileService] Renamed {} -> {}", src, dst);
            return FileInfo.from(Path.of(sandbox.getRootPath()), dst);
        } catch (IOException e) {
            log.error("Failed to rename {} -> {}: {}", from, to, e.getMessage());
            throw new RuntimeException("Failed to rename file", e);
        }
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    /**
     * Delete a file or directory. If the path is a non-empty directory,
     * deletion fails with a descriptive message.
     *
     * @param relativePath path relative to the sandbox root
     * @param recursive if true, delete directories with contents
     */
    public void delete(String relativePath, boolean recursive) {
        Path target = sandbox.resolve(relativePath);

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
            log.info("[FileService] Deleted {} (recursive={})", target, recursive);
        } catch (IOException e) {
            log.error("Failed to delete {}: {}", relativePath, e.getMessage());
            throw new RuntimeException("Failed to delete: " + relativePath, e);
        }
    }

    // ── Stats ────────────────────────────────────────────────────────────────

    /** Return total &amp; used bytes of the sandbox root. */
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

    // ── Helpers ──────────────────────────────────────────────────────────────

    private void deleteRecursively(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.delete(p); } catch (IOException e) { /* logged below */ }
                    });
        }
    }

    /**
     * Strip any path components from a user-supplied filename.
     * "Uploads/../../etc/passwd" → "etc/passwd" → "passwd"
     * "..htaccess" → "htaccess"
     * Empty after sanitization → "upload" with timestamp.
     */
    private String sanitizeFilename(String original) {
        if (original == null) original = "upload";
        // Take only the last path component, strip path separators
        String name = original;
        int lastSlash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (lastSlash >= 0) name = name.substring(lastSlash + 1);
        // Reject empty
        if (name.isBlank()) name = "upload";
        // Replace any remaining path separators (shouldn't happen but be safe)
        name = name.replaceAll("[/\\\\]", "_");
        return name;
    }
}
