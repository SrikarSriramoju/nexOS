package com.nexos.files;

import com.nexos.common.PathTraversalException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;

@Component
public class PathSandbox {

    private final String rootPath;

    public PathSandbox(@Value("${nexos.filesystem.root:/DATA}") String rootPath) {
        this.rootPath = normalizeRoot(rootPath);
    }

    private String normalizeRoot(String root) {
        Path path = Paths.get(root).toAbsolutePath().normalize();
        return path.toString();
    }

    public Path resolve(String requestedPath) {
        Objects.requireNonNull(requestedPath, "Path must not be null");

        // Resolve the requested path
        Path requested = Paths.get(requestedPath).toAbsolutePath().normalize();

        // Resolve against the root
        Path resolved;
        if (requested.isAbsolute()) {
            // If absolute path provided, normalize it
            resolved = requested;
        } else {
            // Relative path - resolve against root
            resolved = Paths.get(rootPath).resolve(requested).toAbsolutePath().normalize();
        }

        // Verify the resolved path is within the allowed root
        if (!isWithinRoot(resolved)) {
            throw new PathTraversalException(
                    "Path traversal attempt detected: " + requestedPath);
        }

        return resolved;
    }

    public Path resolveRelative(String relativePath) {
        return resolve(relativePath);
    }

    public boolean isWithinRoot(Path path) {
        String normalizedPath = path.toAbsolutePath().normalize().toString();
        String normalizedRoot = Paths.get(rootPath).toAbsolutePath().normalize().toString();

        // Check if path starts with root
        if (!normalizedPath.startsWith(normalizedRoot)) {
            return false;
        }

        // Ensure it's either the root itself or a subdirectory
        // Allow exact root match or paths that continue with separator
        if (normalizedPath.equals(normalizedRoot)) {
            return true;
        }

        // Must be a subdirectory (root + separator + something)
        return normalizedPath.startsWith(normalizedRoot + java.io.File.separator);
    }

    public String getRootPath() {
        return rootPath;
    }

    public boolean isDirectory(Path path) {
        return java.nio.file.Files.isDirectory(path);
    }

    public boolean exists(Path path) {
        return java.nio.file.Files.exists(path);
    }

    public boolean isReadable(Path path) {
        return java.nio.file.Files.isReadable(path);
    }
}