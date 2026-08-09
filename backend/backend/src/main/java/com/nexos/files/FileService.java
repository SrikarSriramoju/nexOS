package com.nexos.files;

import com.nexos.common.PathTraversalException;
import com.nexos.common.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class FileService {

    private final PathSandbox pathSandbox;

    public List<FileItem> listFiles(String path) throws IOException {
        Path dir = pathSandbox.resolve(path);
        if (!pathSandbox.isDirectory(dir)) {
            throw new IllegalArgumentException("Path is not a directory: " + path);
        }

        List<FileItem> items = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.forEach(entry -> {
                try {
                    BasicFileAttributes attrs = Files.readAttributes(entry, BasicFileAttributes.class);
                    String name = entry.getFileName().toString();
                    boolean isDir = attrs.isDirectory();
                    long size = isDir ? 0 : attrs.size();
                    Instant modifiedTime = attrs.lastModifiedTime().toInstant();

                    items.add(new FileItem(
                            entry.toString(),
                            name,
                            isDir ? "directory" : "file",
                            size,
                            modifiedTime
                    ));
                } catch (IOException e) {
                    log.warn("Failed to read file attributes for {}", entry, e);
                }
            });
        }

        // Sort: directories first, then files, both alphabetically
        items.sort(Comparator
                .comparing((FileItem f) -> f.type().equals("directory") ? 0 : 1)
                .thenComparing(FileItem::name, String.CASE_INSENSITIVE_ORDER));

        return items;
    }

    public void createDirectory(String parentPath, String name) throws IOException {
        Path parent = pathSandbox.resolve(parentPath);
        if (!pathSandbox.isDirectory(parent)) {
            throw new IllegalArgumentException("Parent path is not a directory: " + parentPath);
        }

        // Validate name
        validateName(name);

        Path newDir = parent.resolve(name).normalize();
        if (!pathSandbox.isWithinRoot(newDir)) {
            throw new PathTraversalException("Invalid directory path");
        }

        Files.createDirectories(newDir);
    }

    public void delete(String path) throws IOException {
        Path target = pathSandbox.resolve(path);
        if (!Files.exists(target)) {
            throw new ResourceNotFoundException("File or directory not found: " + path);
        }

        if (Files.isDirectory(target)) {
            // Only allow deletion of empty directories
            try (Stream<Path> stream = Files.list(target)) {
                if (stream.findAny().isPresent()) {
                    throw new IllegalArgumentException("Directory is not empty: " + path);
                }
            }
            Files.delete(target);
        } else {
            Files.delete(target);
        }
    }

    public void rename(String sourcePath, String newName) throws IOException {
        Path source = pathSandbox.resolve(sourcePath);
        if (!Files.exists(source)) {
            throw new ResourceNotFoundException("Source not found: " + sourcePath);
        }

        validateName(newName);

        Path parent = source.getParent();
        Path target = parent.resolve(newName).normalize();

        if (!pathSandbox.isWithinRoot(target)) {
            throw new PathTraversalException("Invalid target path");
        }

        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    public void move(String sourcePath, String destinationParentPath) throws IOException {
        Path source = pathSandbox.resolve(sourcePath);
        if (!Files.exists(source)) {
            throw new ResourceNotFoundException("Source not found: " + sourcePath);
        }

        Path destParent = pathSandbox.resolve(destinationParentPath);
        if (!pathSandbox.isDirectory(destParent)) {
            throw new IllegalArgumentException("Destination is not a directory: " + destinationParentPath);
        }

        Path target = destParent.resolve(source.getFileName()).normalize();

        if (!pathSandbox.isWithinRoot(target)) {
            throw new PathTraversalException("Invalid target path");
        }

        if (Files.exists(target)) {
            throw new IllegalArgumentException("Target already exists: " + target);
        }

        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    public void copy(String sourcePath, String destinationParentPath) throws IOException {
        Path source = pathSandbox.resolve(sourcePath);
        if (!Files.exists(source)) {
            throw new ResourceNotFoundException("Source not found: " + sourcePath);
        }

        Path destParent = pathSandbox.resolve(destinationParentPath);
        if (!pathSandbox.isDirectory(destParent)) {
            throw new IllegalArgumentException("Destination is not a directory: " + destinationParentPath);
        }

        Path target = destParent.resolve(source.getFileName()).normalize();

        if (!pathSandbox.isWithinRoot(target)) {
            throw new PathTraversalException("Invalid target path");
        }

        if (Files.exists(target)) {
            throw new IllegalArgumentException("Target already exists: " + target);
        }

        if (Files.isDirectory(source)) {
            copyDirectory(source, target);
        } else {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public Resource download(String path) throws IOException {
        Path file = pathSandbox.resolve(path);
        if (!Files.exists(file)) {
            throw new ResourceNotFoundException("File not found: " + path);
        }

        if (Files.isDirectory(file)) {
            throw new IllegalArgumentException("Cannot download a directory: " + path);
        }

        Resource resource = new UrlResource(file.toUri());
        if (!resource.exists() || !resource.isReadable()) {
            throw new ResourceNotFoundException("File not readable: " + path);
        }

        return resource;
    }

    public void upload(String parentPath, MultipartFile file) throws IOException {
        Path parent = pathSandbox.resolve(parentPath);
        if (!pathSandbox.isDirectory(parent)) {
            throw new IllegalArgumentException("Parent path is not a directory: " + parentPath);
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("Invalid filename");
        }

        // Sanitize filename
        String filename = Paths.get(originalFilename).getFileName().toString();
        validateName(filename);

        Path target = parent.resolve(filename).normalize();

        if (!pathSandbox.isWithinRoot(target)) {
            throw new PathTraversalException("Invalid target path");
        }

        Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
    }

    public void uploadMultiple(String parentPath, List<MultipartFile> files) throws IOException {
        for (MultipartFile file : files) {
            upload(parentPath, file);
        }
    }

    private void copyDirectory(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path relativePath = source.relativize(dir);
                Path targetDir = target.resolve(relativePath);
                Files.createDirectories(targetDir);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path relativePath = source.relativize(file);
                Path targetFile = target.resolve(relativePath);
                Files.copy(file, targetFile, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void validateName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Name cannot be empty");
        }

        // Prevent reserved names and path traversal
        String trimmed = name.trim();
        if (trimmed.equals(".") || trimmed.equals("..")) {
            throw new IllegalArgumentException("Invalid name");
        }

        if (trimmed.contains("/") || trimmed.contains("\\")) {
            throw new IllegalArgumentException("Name cannot contain path separators");
        }

        if (trimmed.length() > 255) {
            throw new IllegalArgumentException("Name too long (max 255 characters)");
        }
    }

    public record FileItem(
            String path,
            String name,
            String type, // "file" or "directory"
            long size,
            Instant modifiedTime
    ) {}
}