package com.nexos.files;

import com.nexos.files.dto.DeleteRequest;
import com.nexos.files.dto.FileInfo;
import com.nexos.files.dto.RenameRequest;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * REST surface for the sandboxed file manager.
 *
 * <p>Every operation is gated by the file API auth (per doc 7 §6) and every
 * path is sandboxed to /DATA via {@link FileService}.
 *
 * <p>Per architecture doc 3 §3:
 * <pre>
 *   GET    /api/files?path=...
 *   POST   /api/files/folder
 *   POST   /api/files/upload
 *   DELETE /api/files
 *   POST   /api/files/move
 * </pre>
 */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    /** Health / capability check. */
    @GetMapping("/stats")
    public ResponseEntity<FileService.StorageStats> stats() {
        return ResponseEntity.ok(fileService.storageStats());
    }

    /**
     * List directory contents. {@code path} is relative to the sandbox root.
     * Empty or missing path = root of the sandbox.
     */
    @GetMapping
    public ResponseEntity<List<FileInfo>> list(
            @RequestParam(value = "path", defaultValue = "") String path
    ) {
        return ResponseEntity.ok(fileService.list(path));
    }

    /**
     * Create a directory.
     */
    @PostMapping("/folder")
    public ResponseEntity<FileInfo> createFolder(@Valid @RequestBody CreateFolderRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                fileService.createDirectory(req.path())
        );
    }

    /**
     * Upload a file. Multipart form with field "file" and an optional
     * "relativePath" form field (the target directory).
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileInfo> upload(
            @RequestPart("file") MultipartFile file,
            @RequestPart(value = "relativePath", required = false) String relativePath
    ) {
        if (relativePath == null) {
            relativePath = "";
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(
                fileService.upload(relativePath, file)
        );
    }

    /**
     * Download a file. Streams the content with the original filename in the
     * Content-Disposition header.
     */
    @GetMapping("/download")
    public ResponseEntity<Resource> download(
            @RequestParam("path") String path
    ) {
        Resource resource = fileService.download(path);
        String filename = path.contains("/")
                ? path.substring(path.lastIndexOf('/') + 1)
                : path;

        // Encode for the Content-Disposition header (RFC 5987)
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replace("+", "%20");

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + encoded + "\"; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }

    /**
     * Rename / move a file or directory.
     */
    @PostMapping("/move")
    public ResponseEntity<FileInfo> move(@Valid @RequestBody RenameRequest req) {
        return ResponseEntity.ok(fileService.rename(req.from(), req.to()));
    }

    /**
     * Delete a file or directory. {@code recursive=true} is required to delete
     * a non-empty directory.
     */
    @DeleteMapping
    public ResponseEntity<Map<String, String>> delete(@Valid @RequestBody DeleteRequest req) {
        fileService.delete(req.path(), req.recursive());
        return ResponseEntity.ok(Map.of("status", "deleted", "path", req.path()));
    }

    // ── DTOs ─────────────────────────────────────────────────────────────────

    public record CreateFolderRequest(String path) {}

    // ── Exception mapping ────────────────────────────────────────────────────

    @ExceptionHandler(com.nexos.files.exception.FileNotFoundException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleNotFound(
            com.nexos.files.exception.FileNotFoundException ex,
            jakarta.servlet.http.HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                com.nexos.common.ApiError.of(
                        HttpStatus.NOT_FOUND.value(),
                        "Not Found",
                        ex.getMessage(),
                        request.getRequestURI()
                )
        );
    }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleIo(
            IOException ex,
            jakarta.servlet.http.HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                com.nexos.common.ApiError.of(
                        HttpStatus.INTERNAL_SERVER_ERROR.value(),
                        "Internal Server Error",
                        ex.getMessage(),
                        request.getRequestURI()
                )
        );
    }
}