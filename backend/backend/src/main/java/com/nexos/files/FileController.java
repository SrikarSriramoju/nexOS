package com.nexos.files;

import com.nexos.common.PathTraversalException;
import com.nexos.common.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;

    @GetMapping
    public ResponseEntity<?> listFiles(@RequestParam(defaultValue = "/DATA") String path) {
        try {
            List<FileService.FileItem> items = fileService.listFiles(path);
            return ResponseEntity.ok(items);
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to list directory"));
        }
    }

    @PostMapping("/directory")
    public ResponseEntity<?> createDirectory(@RequestBody CreateDirectoryRequest request) {
        try {
            fileService.createDirectory(request.path(), request.name());
            return ResponseEntity.ok(Map.of("message", "Directory created"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to create directory"));
        }
    }

    @DeleteMapping
    public ResponseEntity<?> deleteFile(@RequestBody DeleteRequest request) {
        try {
            fileService.delete(request.path());
            return ResponseEntity.ok(Map.of("message", "Deleted"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to delete"));
        }
    }

    @PostMapping("/rename")
    public ResponseEntity<?> rename(@RequestBody RenameRequest request) {
        try {
            fileService.rename(request.sourcePath(), request.newName());
            return ResponseEntity.ok(Map.of("message", "Renamed"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to rename"));
        }
    }

    @PostMapping("/move")
    public ResponseEntity<?> move(@RequestBody MoveCopyRequest request) {
        try {
            fileService.move(request.sourcePath(), request.destinationParentPath());
            return ResponseEntity.ok(Map.of("message", "Moved"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to move"));
        }
    }

    @PostMapping("/copy")
    public ResponseEntity<?> copy(@RequestBody MoveCopyRequest request) {
        try {
            fileService.copy(request.sourcePath(), request.destinationParentPath());
            return ResponseEntity.ok(Map.of("message", "Copied"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to copy"));
        }
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam String path) {
        try {
            Resource resource = fileService.download(path);
            Path filePath = java.nio.file.Paths.get(path);
            String filename = filePath.getFileName().toString();

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(resource);
        } catch (PathTraversalException e) {
            return ResponseEntity.badRequest().build();
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestParam String path,
                                    @RequestParam MultipartFile file) {
        try {
            fileService.upload(path, file);
            return ResponseEntity.ok(Map.of("message", "Uploaded"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to upload"));
        }
    }

    @PostMapping("/upload-multiple")
    public ResponseEntity<?> uploadMultiple(@RequestParam String path,
                                            @RequestParam List<MultipartFile> files) {
        try {
            fileService.uploadMultiple(path, files);
            return ResponseEntity.ok(Map.of("message", "Uploaded " + files.size() + " files"));
        } catch (PathTraversalException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
        } catch (IOException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to upload"));
        }
    }

    public record CreateDirectoryRequest(String path, String name) {}
    public record DeleteRequest(String path) {}
    public record RenameRequest(String sourcePath, String newName) {}
    public record MoveCopyRequest(String sourcePath, String destinationParentPath) {}
}