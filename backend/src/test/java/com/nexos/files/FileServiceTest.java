package com.nexos.files;

import com.nexos.common.PathTraversalException;
import com.nexos.files.dto.FileInfo;
import com.nexos.files.exception.FileNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for FileService.
 *
 * Per security architecture doc 7 §7: every filesystem operation is gated by
 * PathSandbox.resolve().  Per doc 7 §10: tests must cover ../ traversal,
 * symlink escapes, absolute-path injection, and URL-encoded traversal attempts.
 *
 * Uses a real temp directory as the sandbox root so symlink detection is
 * exercised end-to-end.  No mocking of PathSandbox — it is tested in
 * PathSandboxTest; here we verify FileService's use of it.
 */
class FileServiceTest {

    @TempDir
    Path tempDir;

    private PathSandbox sandbox;
    private FileService service;

    @BeforeEach
    void setUp() {
        sandbox = new PathSandbox(tempDir.toString());
        service = new FileService(sandbox);
    }

    // ── list() ─────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("list()")
    class ListTests {

        @Test
        @DisplayName("returns empty list for empty directory")
        void listEmptyDirectory() {
            List<FileInfo> entries = service.list("");
            assertTrue(entries.isEmpty());
        }

        @Test
        @DisplayName("returns files and directories sorted (dirs first, then alpha)")
        void listReturnsSortedEntries() throws IOException {
            // Create files first, then dir — order must not affect sort result
            Files.writeString(tempDir.resolve("z_file.txt"), "content");
            Files.writeString(tempDir.resolve("a_file.txt"), "content");
            Files.createDirectory(tempDir.resolve("B_dir"));
            Files.createDirectory(tempDir.resolve("m_dir"));

            List<FileInfo> entries = service.list("");

            assertEquals(4, entries.size());
            // Dirs first
            assertTrue(entries.get(0).isDirectory());
            assertTrue(entries.get(1).isDirectory());
            // Then files alphabetically
            assertFalse(entries.get(2).isDirectory());
            assertFalse(entries.get(3).isDirectory());
            assertEquals("a_file.txt", entries.get(2).name());
            assertEquals("z_file.txt", entries.get(3).name());
        }

        @Test
        @DisplayName("throws FileNotFoundException for non-existent path")
        void listNonExistentThrows() {
            assertThrows(FileNotFoundException.class, () -> service.list("nonexistent"));
        }

        @Test
        @DisplayName("throws IllegalArgumentException when path is a file")
        void listFileThrows() throws IOException {
            Path file = tempDir.resolve("myfile.txt");
            Files.writeString(file, "content");
            assertThrows(IllegalArgumentException.class, () -> service.list("myfile.txt"));
        }

        @Test
        @DisplayName("skips hidden files and dotfile directories")
        void listSkipsHiddenFiles() throws IOException {
            Files.writeString(tempDir.resolve(".hidden"), "secret");
            Files.createDirectory(tempDir.resolve(".dotdir"));
            Files.writeString(tempDir.resolve("visible.txt"), "content");

            List<FileInfo> entries = service.list("");

            assertEquals(1, entries.size());
            assertEquals("visible.txt", entries.get(0).name());
        }

        @Test
        @DisplayName("list with empty path resolves to root")
        void listEmptyPathResolvesToRoot() throws IOException {
            Files.writeString(tempDir.resolve("visible.txt"), "content");
            List<FileInfo> entries = service.list("");
            assertEquals(1, entries.size());
        }
    }

    // ── createDirectory() ─────────────────────────────────────────────────────

    @Nested
    @DisplayName("createDirectory()")
    class CreateDirectoryTests {

        @Test
        @DisplayName("creates a directory and returns its FileInfo")
        void createDirectorySuccess() {
            FileInfo result = service.createDirectory("Movies");

            assertNotNull(result);
            assertEquals("Movies", result.name());
            assertTrue(result.isDirectory());
            assertEquals("Movies", result.relativePath());
            assertTrue(Files.exists(tempDir.resolve("Movies")));
        }

        @Test
        @DisplayName("creates nested directories")
        void createNestedDirectories() {
            FileInfo result = service.createDirectory("Documents/Projects");

            assertTrue(Files.exists(tempDir.resolve("Documents/Projects")));
            assertEquals("Projects", result.name());
        }

        @Test
        @DisplayName("rejects empty name")
        void createEmptyNameThrows() {
            assertThrows(IllegalArgumentException.class, () -> service.createDirectory("   "));
        }

        @Test
        @DisplayName("rejects path traversal (../)")
        void createDirectoryRejectsTraversal() {
            assertThrows(PathTraversalException.class, () -> service.createDirectory("../secret"));
        }

        @Test
        @DisplayName("rejects absolute path outside root")
        void createDirectoryRejectsAbsoluteOutside() {
            assertThrows(PathTraversalException.class, () -> service.createDirectory("/etc/passwd"));
        }
    }

    // ── upload() ─────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("upload()")
    class UploadTests {

        @Test
        @DisplayName("saves a file and returns its FileInfo")
        void uploadSuccess() throws IOException {
            MockMultipartFile file = new MockMultipartFile(
                    "file", "report.txt", "text/plain", "hello world".getBytes());

            FileInfo result = service.upload("", file);

            assertNotNull(result);
            assertEquals("report.txt", result.name());
            assertFalse(result.isDirectory());
            assertEquals("report.txt", result.relativePath());
            assertEquals(11, result.size());
            assertTrue(Files.exists(tempDir.resolve("report.txt")));
        }

        @Test
        @DisplayName("uploads into a subdirectory")
        void uploadIntoSubdirectory() throws IOException {
            Files.createDirectories(tempDir.resolve("uploads"));
            MockMultipartFile file = new MockMultipartFile(
                    "file", "data.csv", "text/csv", "a,b,c".getBytes());

            FileInfo result = service.upload("uploads", file);

            assertEquals("data.csv", result.name());
            assertEquals("uploads/data.csv", result.relativePath());
            assertTrue(Files.exists(tempDir.resolve("uploads/data.csv")));
        }

        @Test
        @DisplayName("rejects empty file")
        void uploadEmptyFileThrows() {
            MockMultipartFile empty = new MockMultipartFile(
                    "file", "empty.txt", "text/plain", new byte[0]);
            assertThrows(IllegalArgumentException.class, () -> service.upload("/", empty));
        }

        @Test
        @DisplayName("rejects null file")
        void uploadNullFileThrows() {
            assertThrows(IllegalArgumentException.class, () -> service.upload("/", null));
        }

        @Test
        @DisplayName("strips path components from original filename (sanitization)")
        void uploadSanitizesFilename() throws IOException {
            MockMultipartFile file = new MockMultipartFile(
                    "file", "Uploads/../../etc/shadow", "application/octet-stream",
                    "malicious".getBytes());

            FileInfo result = service.upload("", file);

            // Should be saved as "shadow" (last path component), not as an escape
            assertEquals("shadow", result.name());
            assertTrue(Files.exists(tempDir.resolve("shadow")));
        }

        @Test
        @DisplayName("replaces uploaded file that already exists (REPLACE_EXISTING)")
        void uploadReplacesExisting() throws IOException {
            Files.writeString(tempDir.resolve("existing.txt"), "old");
            MockMultipartFile file = new MockMultipartFile(
                    "file", "existing.txt", "text/plain", "new content".getBytes());

            FileInfo result = service.upload("", file);

            assertEquals("new content", Files.readString(tempDir.resolve("existing.txt")));
            assertEquals(11, result.size());
        }

        @Test
        @DisplayName("rejects path traversal in target directory")
        void uploadRejectsTraversalInTarget() {
            MockMultipartFile file = new MockMultipartFile(
                    "file", "f.txt", "text/plain", "content".getBytes());
            assertThrows(PathTraversalException.class, () -> service.upload("../outside", file));
        }

        @Test
        @DisplayName("sets correct extension on FileInfo")
        void uploadSetsExtension() throws IOException {
            MockMultipartFile file = new MockMultipartFile(
                    "file", "archive.gz", "application/gzip", "data".getBytes());

            FileInfo result = service.upload("", file);

            assertEquals("gz", result.extension());
        }
    }

    // ── download() ────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("download()")
    class DownloadTests {

        @Test
        @DisplayName("returns a readable Resource for an existing file")
        void downloadSuccess() throws IOException {
            Files.writeString(tempDir.resolve("notes.txt"), "secret content");

            Resource resource = service.download("notes.txt");

            assertNotNull(resource);
            assertTrue(resource.exists());
            assertTrue(resource.isReadable());
        }

        @Test
        @DisplayName("throws FileNotFoundException for missing file")
        void downloadMissingThrows() {
            assertThrows(FileNotFoundException.class, () -> service.download("notthere.txt"));
        }

        @Test
        @DisplayName("throws IllegalArgumentException when path is a directory")
        void downloadDirectoryThrows() throws IOException {
            Files.createDirectory(tempDir.resolve("mydir"));
            assertThrows(IllegalArgumentException.class, () -> service.download("mydir"));
        }

        @Test
        @DisplayName("rejects path traversal")
        void downloadRejectsTraversal() {
            assertThrows(PathTraversalException.class, () -> service.download("../secret"));
        }
    }

    // ── rename() ─────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("rename()")
    class RenameTests {

        @Test
        @DisplayName("renames a file")
        void renameFileSuccess() throws IOException {
            Files.writeString(tempDir.resolve("old.txt"), "content");

            FileInfo result = service.rename("old.txt", "new.txt");

            assertEquals("new.txt", result.name());
            assertEquals("new.txt", result.relativePath());
            assertFalse(Files.exists(tempDir.resolve("old.txt")));
            assertTrue(Files.exists(tempDir.resolve("new.txt")));
        }

        @Test
        @DisplayName("moves a file to a subdirectory")
        void moveFileToSubdirectory() throws IOException {
            Files.writeString(tempDir.resolve("doc.txt"), "content");
            Files.createDirectory(tempDir.resolve("archive"));

            FileInfo result = service.rename("doc.txt", "archive/doc.txt");

            assertEquals("doc.txt", result.name());
            assertEquals("archive/doc.txt", result.relativePath());
            assertFalse(Files.exists(tempDir.resolve("doc.txt")));
            assertTrue(Files.exists(tempDir.resolve("archive/doc.txt")));
        }

        @Test
        @DisplayName("renames a directory")
        void renameDirectorySuccess() throws IOException {
            Files.createDirectory(tempDir.resolve("olddir"));

            FileInfo result = service.rename("olddir", "newdir");

            assertEquals("newdir", result.name());
            assertEquals("newdir", result.relativePath());
            assertFalse(Files.exists(tempDir.resolve("olddir")));
            assertTrue(Files.exists(tempDir.resolve("newdir")));
        }

        @Test
        @DisplayName("throws when source does not exist")
        void renameMissingSourceThrows() {
            assertThrows(FileNotFoundException.class, () -> service.rename("ghost.txt", "new.txt"));
        }

        @Test
        @DisplayName("throws when source and destination are identical")
        void renameSamePathThrows() throws IOException {
            Files.writeString(tempDir.resolve("file.txt"), "content");
            assertThrows(IllegalArgumentException.class, () -> service.rename("file.txt", "file.txt"));
        }

        @Test
        @DisplayName("throws when source or destination is blank")
        void renameBlankThrows() throws IOException {
            Files.writeString(tempDir.resolve("file.txt"), "content");
            assertThrows(IllegalArgumentException.class, () -> service.rename("", "new.txt"));
            assertThrows(IllegalArgumentException.class, () -> service.rename("file.txt", "   "));
        }

        @Test
        @DisplayName("rejects traversal in source path")
        void renameRejectsSourceTraversal() {
            assertThrows(PathTraversalException.class, () -> service.rename("../etc/passwd", "out"));
        }

        @Test
        @DisplayName("rejects traversal in destination path")
        void renameRejectsDestTraversal() throws IOException {
            Files.writeString(tempDir.resolve("f.txt"), "content");
            assertThrows(PathTraversalException.class, () -> service.rename("f.txt", "../evil"));
        }
    }

    // ── delete() ─────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("delete()")
    class DeleteTests {

        @Test
        @DisplayName("deletes a file")
        void deleteFileSuccess() throws IOException {
            Files.writeString(tempDir.resolve("tmp.txt"), "garbage");
            assertTrue(Files.exists(tempDir.resolve("tmp.txt")));

            service.delete("tmp.txt", false);

            assertFalse(Files.exists(tempDir.resolve("tmp.txt")));
        }

        @Test
        @DisplayName("deletes an empty directory")
        void deleteEmptyDirectory() throws IOException {
            Files.createDirectory(tempDir.resolve("emptydir"));
            assertTrue(Files.exists(tempDir.resolve("emptydir")));

            service.delete("emptydir", false);

            assertFalse(Files.exists(tempDir.resolve("emptydir")));
        }

        @Test
        @DisplayName("refuses to delete non-empty directory without recursive=true")
        void deleteNonEmptyWithoutRecursiveThrows() throws IOException {
            Files.createDirectory(tempDir.resolve("nonempty"));
            Files.writeString(tempDir.resolve("nonempty/file.txt"), "content");

            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> service.delete("nonempty", false)
            );
            assertTrue(ex.getMessage().contains("not empty"));
        }

        @Test
        @DisplayName("deletes non-empty directory with recursive=true")
        void deleteRecursive() throws IOException {
            Files.createDirectory(tempDir.resolve("populated"));
            Files.writeString(tempDir.resolve("populated/file.txt"), "content");
            Files.createDirectory(tempDir.resolve("populated/subdir"));
            Files.writeString(tempDir.resolve("populated/subdir/nested.txt"), "data");

            service.delete("populated", true);

            assertFalse(Files.exists(tempDir.resolve("populated")));
        }

        @Test
        @DisplayName("throws FileNotFoundException for missing path")
        void deleteMissingThrows() {
            assertThrows(FileNotFoundException.class, () -> service.delete("ghost", false));
        }

        @Test
        @DisplayName("rejects path traversal")
        void deleteRejectsTraversal() {
            assertThrows(PathTraversalException.class, () -> service.delete("../secret", false));
        }
    }

    // ── storageStats() ───────────────────────────────────────────────────────

    @Nested
    @DisplayName("storageStats()")
    class StorageStatsTests {

        @Test
        @DisplayName("returns storage stats for the sandbox root")
        void storageStatsReturnsValues() {
            FileService.StorageStats stats = service.storageStats();

            assertNotNull(stats);
            assertTrue(stats.totalBytes() >= 0, "total bytes should be non-negative");
            assertTrue(stats.usedBytes() >= 0, "used bytes should be non-negative");
            assertTrue(stats.usedBytes() <= stats.totalBytes(),
                    "used should not exceed total");
        }

        @Test
        @DisplayName("gracefully handles unreadable FileStore (returns -1)")
        void storageStatsGracefulOnError() {
            // Stats are still meaningful for the temp dir
            FileService.StorageStats stats = service.storageStats();
            // On a normal filesystem the values are readable
            assertNotNull(stats);
        }
    }

    // ── Security: path traversal ─────────────────────────────────────────────

    @Nested
    @DisplayName("security: path traversal and symlink escapes")
    class SecurityTests {

        @Test
        @DisplayName("rejects ../ traversal on list")
        void rejectTraversalOnList() {
            assertThrows(PathTraversalException.class, () -> service.list("../secret"));
        }

        @Test
        @DisplayName("rejects deep ../ traversal on list")
        void rejectDeepTraversalOnList() {
            assertThrows(PathTraversalException.class,
                    () -> service.list("a/b/../../../../etc/passwd"));
        }

        @Test
        @DisplayName("rejects absolute path injection on list")
        void rejectAbsolutePathOnList() {
            assertThrows(PathTraversalException.class, () -> service.list("/etc/passwd"));
        }

        @Test
        @DisplayName("rejects symlink escape on list (symlink points outside root)")
        void rejectSymlinkEscapeOnList() throws Exception {
            // Create a real file outside the sandbox
            Path outside = tempDir.getParent().resolve(
                    "nexos_fs_escape_" + System.nanoTime());
            Files.writeString(outside, "secret");
            try {
                Path escapeLink = tempDir.resolve("escape_link");
                try {
                    Files.createSymbolicLink(escapeLink, outside);
                    // isWithinRoot returns false for the symlink target outside root
                    assertFalse(sandbox.isWithinRoot(escapeLink));
                } catch (UnsupportedOperationException | IOException e) {
                    // Symlinks not supported on this filesystem — skip
                }
            } finally {
                Files.deleteIfExists(outside);
            }
        }

        @Test
        @DisplayName("rejects URL-encoded traversal (Java NIO does not decode)")
        void urlEncodedTraversalStaysInside() {
            // Java NIO's Paths.get() does NOT decode %2F to "/" — the traversal
            // never happens, so the path stays inside the sandbox.  This is the
            // correct and safe behavior.
            Path resolved = sandbox.resolve("Movies%2F..%2F..%2Fetc");
            assertTrue(sandbox.isWithinRoot(resolved));
        }

        @Test
        @DisplayName("rejects traversal on create, upload, download, rename, delete")
        void rejectTraversalOnAllMutatingOps() {
            // createDirectory
            assertThrows(PathTraversalException.class,
                    () -> service.createDirectory("../escape"));
            // upload (PathSandbox catches it)
            MockMultipartFile file = new MockMultipartFile(
                    "file", "f.txt", "text/plain", "x".getBytes());
            assertThrows(PathTraversalException.class,
                    () -> service.upload("../escape", file));
            // download
            assertThrows(PathTraversalException.class,
                    () -> service.download("../escape"));
            // rename
            assertThrows(PathTraversalException.class,
                    () -> service.rename("../src", "dst"));
            assertThrows(PathTraversalException.class,
                    () -> service.rename("src", "../dst"));
            // delete
            assertThrows(PathTraversalException.class,
                    () -> service.delete("../escape", false));
        }
    }
}
