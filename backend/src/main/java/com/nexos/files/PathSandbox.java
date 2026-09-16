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
 * Path sandboxing — enforces that filesystem operations stay within the
 * configured root directory. This is the single choke-point for paths built
 * from user input.
 */
@Component
public class PathSandbox {

    private final String rootPath;
    private final Path root;

    public PathSandbox(@Value("${nexos.filesystem.root:/DATA}") String rootPath) {
        this.root = Paths.get(rootPath).toAbsolutePath().normalize();
        this.rootPath = this.root.toString();
    }

    /**
     * Resolve a user path and validate both lexical traversal and the real
     * filesystem target. Existing paths are resolved with toRealPath(). For a
     * new path, the nearest existing ancestor is resolved so a symlinked
     * parent cannot silently redirect a create/upload outside the sandbox.
     */
    public Path resolve(String requestedPath) {
        Objects.requireNonNull(requestedPath, "Path must not be null");
        if (requestedPath.isEmpty()) {
            throw new PathTraversalException("Path traversal attempt detected: (empty path)");
        }

        Path requested = Paths.get(requestedPath);
        Path resolved = requested.isAbsolute()
                ? requested.toAbsolutePath().normalize()
                : root.resolve(requested).normalize();

        if (!isLexicallyWithinRoot(resolved)) {
            throw new PathTraversalException("Path traversal attempt detected");
        }
        if (!isWithinRoot(resolved)) {
            throw new PathTraversalException("Path traversal attempt detected");
        }
        return resolved;
    }

    /**
     * Revalidate a resolved path immediately before a filesystem operation.
     * This narrows the symlink TOCTOU window and also checks an existing target
     * after the caller has resolved its parent/destination.
     */
    public Path validateForOperation(Path path) {
        if (path == null || !isLexicallyWithinRoot(path.toAbsolutePath().normalize())
                || !isWithinRoot(path.toAbsolutePath().normalize())) {
            throw new PathTraversalException("Path traversal attempt detected");
        }
        return path.toAbsolutePath().normalize();
    }

    /**
     * Verify that a path and its real filesystem target remain inside the root.
     * For a non-existent target, the nearest existing ancestor is checked.
     */
    public boolean isWithinRoot(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        if (!isLexicallyWithinRoot(normalized)) {
            return false;
        }

        try {
            Path existing = normalized;
            while (!Files.exists(existing)) {
                existing = existing.getParent();
                if (existing == null) {
                    return false;
                }
            }
            Path real = existing.toRealPath();
            return isLexicallyWithinRoot(real);
        } catch (IOException e) {
            return false;
        }
    }

    private boolean isLexicallyWithinRoot(Path path) {
        return path.equals(root) || path.startsWith(root);
    }

    public String getRootPath() {
        return rootPath;
    }
}
