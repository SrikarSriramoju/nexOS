package com.nexos.files;

import com.nexos.audit.AuditLogService;
import com.nexos.common.PathTraversalException;
import com.nexos.files.exception.FileTooLargeException;
import com.nexos.files.exception.FileTypeNotAllowedException;
import com.nexos.files.exception.HiddenFileAccessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FileServiceSecurityTest {

    @TempDir
    Path tempDir;

    private PathSandbox sandbox;
    private AuditLogService audit;
    private FileService service;

    @BeforeEach
    void setUp() {
        sandbox = new PathSandbox(tempDir.toString());
        audit = new AuditLogService(tempDir.toString());
        service = new FileService(sandbox, audit, 1, "");
    }

    @Test
    void rejectsHiddenFileOperations() throws Exception {
        Files.writeString(tempDir.resolve(".env"), "SECRET=hidden");

        assertThrows(HiddenFileAccessException.class, () -> service.download(".env"));
        assertThrows(HiddenFileAccessException.class, () -> service.rename(".env", "visible.txt"));
        assertThrows(HiddenFileAccessException.class, () -> service.delete(".env", false));
        assertThrows(HiddenFileAccessException.class, () -> service.createDirectory(".hidden"));
        assertThrows(HiddenFileAccessException.class, () -> service.upload("", multipart(".env", "secret")));
    }

    @Test
    void listContinuesToHideDotFiles() throws Exception {
        Files.writeString(tempDir.resolve("visible.txt"), "visible");
        Files.writeString(tempDir.resolve(".env"), "hidden");

        assertEquals(1, service.list("").size());
        assertEquals("visible.txt", service.list("").get(0).name());
    }

    @Test
    void rejectsBlockedExtensionsCaseInsensitively() {
        assertThrows(FileTypeNotAllowedException.class,
                () -> service.upload("", multipart("run.SH", "echo blocked")));
        assertThrows(FileTypeNotAllowedException.class,
                () -> service.upload("", multipart("program.exe", "blocked")));
        assertThrows(FileTypeNotAllowedException.class,
                () -> service.upload("", multipart("script.Py", "blocked")));
    }

    @Test
    void allowListOverridesDefaultBlockedList() throws Exception {
        FileService allowListService = new FileService(sandbox, audit, 1, "txt,pdf");

        assertDoesNotThrow(() -> allowListService.upload("", multipart("notes.txt", "ok")));
        assertThrows(FileTypeNotAllowedException.class,
                () -> allowListService.upload("", multipart("image.jpg", "not allowed")));
        assertThrows(FileTypeNotAllowedException.class,
                () -> allowListService.upload("", multipart("script.py", "not allowed")));
    }

    @Test
    void rejectsUploadsOverConfiguredLimit() {
        byte[] data = new byte[1024 * 1024 + 1];
        assertThrows(FileTooLargeException.class,
                () -> service.upload("", new MockMultipartFile("file", "large.txt", "text/plain", data)));
    }

    @Test
    void writesAuditEventWithUserActionTargetAndTimestamp() throws Exception {
        service.upload("", multipart("audit.txt", "hello"), 42L, "127.0.0.1");
        service.createDirectory("audit-dir", 42L, "127.0.0.1");
        service.rename("audit.txt", "renamed.txt", 42L, "127.0.0.1");
        service.download("renamed.txt", 42L, "127.0.0.1");
        service.delete("renamed.txt", false, 42L, "127.0.0.1");

        String auditLog = Files.readString(audit.getAuditFile());
        assertTrue(auditLog.contains("\"userId\":42"));
        assertTrue(auditLog.contains("\"sourceIp\":\"127.0.0.1\""));
        assertTrue(auditLog.contains("\"action\":\"FILE_UPLOAD\""));
        assertTrue(auditLog.contains("\"action\":\"FILE_CREATE_DIR\""));
        assertTrue(auditLog.contains("\"action\":\"FILE_RENAME\""));
        assertTrue(auditLog.contains("\"action\":\"FILE_DOWNLOAD\""));
        assertTrue(auditLog.contains("\"action\":\"FILE_DELETE\""));
        assertTrue(auditLog.contains("\"target\":\"audit.txt\""));
        assertTrue(auditLog.contains("\"target\":\"audit-dir\""));
        assertTrue(auditLog.contains("\"target\":\"renamed.txt\""));
        assertTrue(auditLog.contains("\"result\":\"success\""));
        assertTrue(auditLog.contains("\"timestamp\":\""));
    }

    @Test
    void auditFileUsesOwnerOnlyPermissionsWhenPosixIsAvailable() throws Exception {
        service.upload("", multipart("permissions.txt", "audit"), 7L, "127.0.0.1");

        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(audit.getAuditFile());
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), permissions);
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX filesystems are supported by the audit service.
        }
    }

    @Test
    void auditRecordIsStructuredJsonLines() throws Exception {
        service.upload("", multipart("structured.txt", "audit"), 9L, "10.0.0.2");

        List<String> lines = Files.readAllLines(audit.getAuditFile());
        assertEquals(1, lines.size());
        assertDoesNotThrow(() -> new com.fasterxml.jackson.databind.ObjectMapper().readTree(lines.get(0)));
    }

    @Test
    void rejectsSymlinkedExistingPath() throws Exception {
        Path outside = tempDir.getParent().resolve("nexos-security-outside-" + System.nanoTime());
        Files.writeString(outside, "secret");
        try {
            Path link = tempDir.resolve("outside-link");
            try {
                Files.createSymbolicLink(link, outside);
                assertThrows(PathTraversalException.class, () -> service.download("outside-link"));
                assertThrows(PathTraversalException.class, () -> service.delete("outside-link", false));
            } catch (UnsupportedOperationException e) {
                // Symlinks are unavailable on this platform.
            }
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void rejectsSymlinkedParentForNewUpload() throws Exception {
        Path outside = tempDir.getParent().resolve("nexos-security-parent-" + System.nanoTime());
        Files.createDirectory(outside);
        try {
            Path link = tempDir.resolve("linked-dir");
            try {
                Files.createSymbolicLink(link, outside);
                assertThrows(PathTraversalException.class,
                        () -> service.upload("linked-dir", multipart("file.txt", "must stay inside")));
                assertFalse(Files.exists(outside.resolve("file.txt")));
            } catch (UnsupportedOperationException e) {
                // Symlinks are unavailable on this platform.
            }
        } finally {
            Files.deleteIfExists(outside.resolve("file.txt"));
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void preservesTraversalExceptionPrecedenceForDotDot() {
        assertThrows(PathTraversalException.class, () -> service.download("../outside.txt"));
        assertThrows(PathTraversalException.class, () -> service.delete("../outside.txt", false));
        assertThrows(PathTraversalException.class, () -> service.rename("../outside.txt", "safe.txt"));
    }

    private MockMultipartFile multipart(String filename, String content) {
        return new MockMultipartFile("file", filename, "text/plain", content.getBytes());
    }
}
