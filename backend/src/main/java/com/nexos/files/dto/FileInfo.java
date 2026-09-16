package com.nexos.files.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A read-only view of a file or directory inside the sandbox.
 *
 * <p>Paths are returned relative to the sandbox root (e.g. "Movies/2024.jpg")
 * so the UI can construct breadcrumbs without ever seeing the real
 * filesystem path (/DATA/Movies/2024.jpg).
 */
public record FileInfo(
        String name,
        String relativePath,
        boolean isDirectory,
        long size,
        @JsonFormat(shape = JsonFormat.Shape.NUMBER, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS")
        java.time.Instant lastModified,
        String extension
) {
    /**
     * Build a FileInfo from a resolved (already sandboxed) Path.
     *
     * @param root the sandbox root, used to compute the relative path
     */
    public static FileInfo from(Path root, Path resolved) {
        String name = resolved.getFileName().toString();
        String relativePath = root.relativize(resolved).toString();
        boolean isDirectory = Files.isDirectory(resolved);
        long size;
        java.time.Instant lastModified;
        String extension = "";
        try {
            if (isDirectory) {
                size = -1;
                lastModified = Files.getLastModifiedTime(resolved).toInstant();
            } else {
                size = Files.size(resolved);
                lastModified = Files.getLastModifiedTime(resolved).toInstant();
                int dot = name.lastIndexOf('.');
                if (dot > 0 && dot < name.length() - 1) {
                    extension = name.substring(dot + 1).toLowerCase();
                }
            }
        } catch (java.io.IOException e) {
            size = -1;
            lastModified = java.time.Instant.EPOCH;
        }
        return new FileInfo(name, relativePath, isDirectory, size, lastModified, extension);
    }
}