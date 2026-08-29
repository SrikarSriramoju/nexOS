package com.nexos.files;

import com.nexos.common.PathTraversalException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;

/**
 * Path sandboxing — enforces that all filesystem operations stay within the
 * configured root directory (e.g. /DATA). This is the single choke-point for
 * every path the application constructs from user input.
 *
 * <p>Per security architecture doc 7 §7: PathSandbox is mandatory on every
 * filesystem operation, no exceptions.
 */
@Component
public class PathSandbox {

    private final String rootPath;

    public PathSandbox(@Value("${nexos.filesystem.root:/DATA}") String rootPath) {
        this.rootPath = Paths.get(rootPath).toAbsolutePath().normalize().toString();
    }

    /**
     * Resolve {@code requestedPath} and verify it stays within the sandbox root.
     *
     * @throws PathTraversalException if the path escapes the root
     */
    public Path resolve(String requestedPath) {
        Objects.requireNonNull(requestedPath, "Path must not be null");

        if (requestedPath.isEmpty()) {
            throw new PathTraversalException("Path traversal attempt detected: (empty path)");
        }

        Path requested = Paths.get(requestedPath);

        Path resolved;
        if (requested.isAbsolute()) {
            resolved = requested.toAbsolutePath().normalize();
        } else {
            resolved = Paths.get(rootPath, requestedPath).normalize();
        }

        if (!isWithinRoot(resolved)) {
            throw new PathTraversalException("Path traversal attempt detected: " + requestedPath);
        }

        return resolved;
    }

    /**
     * Verify that {@code path} stays within the sandbox root, even when
     * symlinks are followed. Returns true only if the path resolves to
     * either the root itself or a descendant of the root after symlink
     * resolution.
     */
    public boolean isWithinRoot(Path path) {
        String normalized = path.toAbsolutePath().normalize().toString();
        if (normalized.equals(rootPath)) {
            return true;
        }
        if (!normalized.startsWith(rootPath + java.io.File.separator)) {
            return false;
        }
        // Symlink check: if the path exists on disk, follow it. If the real
        // path is outside the root, reject — this catches symlink-based escapes.
        try {
            if (Files.exists(path)) {
                Path real = path.toRealPath();
                String realNormalized = real.toString();
                if (realNormalized.equals(rootPath)) {
                    return true;
                }
                return realNormalized.startsWith(rootPath + java.io.File.separator);
            }
        } catch (IOException e) {
            return false;
        }
        return true;
    }

    public String getRootPath() {
        return rootPath;
    }
}
