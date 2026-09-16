package com.nexos.files;

import com.nexos.auth.User;
import com.nexos.files.dto.DeleteRequest;
import com.nexos.files.dto.FileInfo;
import com.nexos.files.dto.RenameRequest;
import com.nexos.files.exception.FileNotFoundException;
import com.nexos.files.exception.FileTooLargeException;
import com.nexos.files.exception.FileTypeNotAllowedException;
import com.nexos.files.exception.HiddenFileAccessException;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** REST surface for the sandboxed file manager. */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    @GetMapping("/stats")
    public ResponseEntity<FileService.StorageStats> stats() {
        return ResponseEntity.ok(fileService.storageStats());
    }

    @GetMapping
    public ResponseEntity<List<FileInfo>> list(
            @RequestParam(value = "path", defaultValue = "") String path) {
        return ResponseEntity.ok(fileService.list(path));
    }

    @PostMapping("/folder")
    public ResponseEntity<FileInfo> createFolder(
            @Valid @RequestBody CreateFolderRequest req,
            Authentication authentication,
            jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                fileService.createDirectory(req.path(), userId(authentication), request.getRemoteAddr()));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileInfo> upload(
            @RequestPart("file") MultipartFile file,
            @RequestPart(value = "relativePath", required = false) String relativePath,
            Authentication authentication,
            jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                fileService.upload(relativePath == null ? "" : relativePath, file,
                        userId(authentication), request.getRemoteAddr()));
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(
            @RequestParam("path") String path,
            Authentication authentication,
            jakarta.servlet.http.HttpServletRequest request) {
        Resource resource = fileService.download(path, userId(authentication), request.getRemoteAddr());
        String filename = path.contains("/")
                ? path.substring(path.lastIndexOf('/') + 1)
                : path;
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + encoded + "\"; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }

    @PostMapping("/move")
    public ResponseEntity<FileInfo> move(
            @Valid @RequestBody RenameRequest req,
            Authentication authentication,
            jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.ok(fileService.rename(req.from(), req.to(),
                userId(authentication), request.getRemoteAddr()));
    }

    @DeleteMapping
    public ResponseEntity<Map<String, String>> delete(
            @Valid @RequestBody DeleteRequest req,
            Authentication authentication,
            jakarta.servlet.http.HttpServletRequest request) {
        fileService.delete(req.path(), req.recursive(), userId(authentication), request.getRemoteAddr());
        return ResponseEntity.ok(Map.of("status", "deleted", "path", req.path()));
    }

    public record CreateFolderRequest(String path) {}

    private Long userId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof User user) {
            return user.getId();
        }
        return null;
    }

    @ExceptionHandler(FileNotFoundException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleNotFound(
            FileNotFoundException ex, jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                com.nexos.common.ApiError.of(404, "Not Found", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(HiddenFileAccessException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleHidden(
            HiddenFileAccessException ex, jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                com.nexos.common.ApiError.of(404, "Not Found", "File not found", request.getRequestURI()));
    }

    @ExceptionHandler(FileTypeNotAllowedException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleBlockedType(
            FileTypeNotAllowedException ex, jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                com.nexos.common.ApiError.of(400, "Bad Request", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(FileTooLargeException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleTooLarge(
            FileTooLargeException ex, jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(
                com.nexos.common.ApiError.of(413, "Payload Too Large", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<com.nexos.common.ApiError> handleBadRequest(
            IllegalArgumentException ex, jakarta.servlet.http.HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                com.nexos.common.ApiError.of(400, "Bad Request", ex.getMessage(), request.getRequestURI()));
    }
}
