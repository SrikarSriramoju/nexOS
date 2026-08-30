package com.nexos.apps;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexos.docker.ContainerSpec;
import com.nexos.docker.DockerException;
import com.nexos.docker.DockerOperations;
import com.nexos.docker.DockerService;
import com.nexos.files.PathSandbox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for AppInstallerService.
 *
 * These tests stub both the catalog and the Docker client, and run with a
 * sandbox root of {@code ./target/test-sandbox/} so the test doesn't depend
 * on /DATA existing.
 */
class AppInstallerServiceTest {

    private AppCatalogService catalog;
    private DockerOperations docker;
    private DockerService dockerService;
    private InstalledAppRepository repo;
    private PathSandbox sandbox;
    private AppInstallerService installer;
    private Path sandboxRoot;

    @BeforeEach
    void setUp() throws IOException {
        catalog = mock(AppCatalogService.class);
        docker = mock(DockerOperations.class);
        dockerService = mock(DockerService.class);
        repo = mock(InstalledAppRepository.class);
        sandboxRoot = Path.of("target/test-sandbox").toAbsolutePath();
        Files.createDirectories(sandboxRoot);
        sandbox = new PathSandbox(sandboxRoot.toString());

        when(dockerService.isAvailable()).thenReturn(true);
        // save → return the entity
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        installer = new AppInstallerService(catalog, docker, dockerService, repo, sandbox, new ObjectMapper());
    }

    private AppDefinition buildDefinition() {
        return new AppDefinition(
                "testapp",
                new AppDefinition.Docker("nginx", "1.27.3-alpine"),
                List.of(new AppDefinition.PortMapping(80, "tcp", 8080)),
                List.of(new AppDefinition.VolumeMapping("data", "/data", "AppData/testapp/data")),
                List.of(new AppDefinition.EnvVar("FOO", "bar", true)),
                new AppDefinition.Requirements(List.of("amd64", "arm64"), 64),
                false
        );
    }

    private CatalogEntry buildEntry() {
        return new CatalogEntry("testapp", "TestApp", "test", "Dev", "icon.png", "1.0", "tester", "https://test");
    }

    @Test
    void successfulInstallPersistsAndStartsContainer() throws IOException {
        var def = buildDefinition();
        var entry = buildEntry();
        when(catalog.getAppDefinition("testapp")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("testapp")).thenReturn(java.util.Optional.of(entry));
        when(docker.createContainer(any())).thenReturn("abc123def456");

        InstalledApp result = installer.install("testapp", null);

        assertNotNull(result);
        assertEquals("testapp", result.getAppId());
        assertEquals("TestApp", result.getAppName());
        assertEquals("abc123def456", result.getContainerId());
        assertEquals("nginx:1.27.3-alpine", result.getImage());

        // Verify pull, create, start were all called
        verify(docker).pullImage("nginx:1.27.3-alpine");
        verify(docker).createContainer(any());
        verify(docker).startContainer("abc123def456");
        verify(repo).save(any());

        // Volume dir should be created
        Path dataDir = sandbox.resolve("AppData/testapp/data");
        assertTrue(Files.exists(dataDir), "Volume dir should be created");
    }

    @Test
    void rejectsImageFromUntrustedRegistry() {
        var def = new AppDefinition(
                "evil",
                new AppDefinition.Docker("malicious.host/spyware", "1.0"),
                List.of(),
                List.of(),
                List.of(),
                new AppDefinition.Requirements(List.of("amd64"), 64),
                false
        );
        when(catalog.getAppDefinition("evil")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("evil")).thenReturn(java.util.Optional.of(
                new CatalogEntry("evil", "Evil", "test", "Dev", "icon", "1.0", "evil", "https://evil")));

        assertThrows(InstallFailedException.class, () -> installer.install("evil", null));
        verify(docker, never()).pullImage(any());
    }

    @Test
    void rejectsArchitectureMismatch() {
        var def = new AppDefinition(
                "arm-only",
                new AppDefinition.Docker("alpine", "3.20"),
                List.of(),
                List.of(),
                List.of(),
                new AppDefinition.Requirements(List.of("riscv64"), 64),
                false
        );
        when(catalog.getAppDefinition("arm-only")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("arm-only")).thenReturn(java.util.Optional.of(
                new CatalogEntry("arm-only", "ArmOnly", "x", "x", "x", "1", "x", "x")));

        assertThrows(InstallFailedException.class, () -> installer.install("arm-only", null));
    }

    @Test
    void sandboxRejectsPathTraversal() {
        var def = new AppDefinition(
                "evil",
                new AppDefinition.Docker("nginx", "1.27.3-alpine"),
                List.of(),
                List.of(new AppDefinition.VolumeMapping("bad", "/data", "../etc/passwd")),
                List.of(),
                new AppDefinition.Requirements(List.of("amd64"), 64),
                false
        );
        when(catalog.getAppDefinition("evil")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("evil")).thenReturn(java.util.Optional.of(
                new CatalogEntry("evil", "Evil", "x", "x", "x", "1", "x", "x")));

        assertThrows(com.nexos.common.PathTraversalException.class, () -> installer.install("evil", null));
        verify(docker, never()).pullImage(any());
    }

    @Test
    void rollbackOnContainerCreateFailure() {
        var def = buildDefinition();
        var entry = buildEntry();
        when(catalog.getAppDefinition("testapp")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("testapp")).thenReturn(java.util.Optional.of(entry));
        when(docker.createContainer(any())).thenThrow(new DockerException("boom"));

        assertThrows(InstallFailedException.class, () -> installer.install("testapp", null));
        verify(docker, never()).removeContainer(any(), anyBoolean());  // no container to remove
        verify(repo, never()).save(any());
    }

    @Test
    void rollbackOnStartFailureRemovesContainer() {
        var def = buildDefinition();
        var entry = buildEntry();
        when(catalog.getAppDefinition("testapp")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("testapp")).thenReturn(java.util.Optional.of(entry));
        when(docker.createContainer(any())).thenReturn("xyz789");
        doThrow(new DockerException("start failed")).when(docker).startContainer("xyz789");

        assertThrows(InstallFailedException.class, () -> installer.install("testapp", null));
        verify(docker).removeContainer("xyz789", true);
    }

    @Test
    void rejectsInstallWhenDockerUnavailable() {
        var def = buildDefinition();
        var entry = buildEntry();
        when(catalog.getAppDefinition("testapp")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("testapp")).thenReturn(java.util.Optional.of(entry));
        when(dockerService.isAvailable()).thenReturn(false);
        assertThrows(InstallFailedException.class, () -> installer.install("testapp", null));
    }

    @Test
    void overridesAreAppliedToPortsVolumesEnv() throws IOException {
        var def = buildDefinition();
        var entry = buildEntry();
        when(catalog.getAppDefinition("testapp")).thenReturn(java.util.Optional.of(def));
        when(catalog.getCatalogEntry("testapp")).thenReturn(java.util.Optional.of(entry));
        when(docker.createContainer(any())).thenReturn("container1");

        var overrides = new AppInstallerService.InstallOverrides(
                Map.of(80, 9090),                              // port override
                Map.of("data", "AppData/testapp/custom"),       // volume path override
                Map.of("FOO", "baz")                            // env override
        );

        installer.install("testapp", overrides);

        ArgumentCaptor<ContainerSpec> captor = ArgumentCaptor.forClass(ContainerSpec.class);
        verify(docker).createContainer(captor.capture());
        ContainerSpec spec = captor.getValue();

        // Port 80 should be mapped to 9090
        assertEquals(9090, spec.ports().get(0).hostPort());
        // Volume should use the overridden path
        assertEquals(sandbox.resolve("AppData/testapp/custom").toString(), spec.volumes().get(0).hostPath());
        // Env should use the override
        assertTrue(spec.env().contains("FOO=baz"));

        // Custom volume dir should also be created
        assertTrue(Files.exists(sandbox.resolve("AppData/testapp/custom")));
    }

    @Test
    void uninstallRemovesContainerAndDeletesRecord() {
        InstalledApp app = InstalledApp.builder()
                .id(42L)
                .appId("testapp")
                .appName("TestApp")
                .containerId("abc123")
                .image("nginx:1.27.3-alpine")
                .build();
        when(repo.findById(42L)).thenReturn(java.util.Optional.of(app));

        installer.uninstallById(42L, false);

        verify(docker).removeContainer("abc123", true);
        verify(repo).delete(app);
    }

    @Test
    void uninstallByMissingIdThrowsAppNotFound() {
        when(repo.findById(99L)).thenReturn(java.util.Optional.empty());
        assertThrows(AppNotFoundException.class, () -> installer.uninstallById(99L, false));
    }
}
