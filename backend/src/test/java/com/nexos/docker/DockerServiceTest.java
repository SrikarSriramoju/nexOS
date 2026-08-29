package com.nexos.docker;

import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.ContainerPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link DockerService}.
 *
 * The service depends on a {@link DockerOperations} interface, so these tests
 * mock the docker-java fluent API at a stable boundary without needing the
 * real Docker socket.
 */
class DockerServiceTest {

    private DockerOperations ops;
    private DockerService service;

    @BeforeEach
    void setUp() {
        ops = mock(DockerOperations.class);
    }

    // ── Availability ────────────────────────────────────────────────────────

    @Test
    void availableOnConstructionWhenPingSucceeds() {
        when(ops.ping()).thenReturn(true);
        service = new DockerService(ops);
        assertTrue(service.isAvailable());
    }

    @Test
    void unavailableOnConstructionWhenPingFails() {
        when(ops.ping()).thenReturn(false);
        service = new DockerService(ops);
        assertFalse(service.isAvailable());
    }

    // ── listContainers ──────────────────────────────────────────────────────

    @Test
    void listContainers_returnsEmptyListWhenNoContainers() {
        when(ops.ping()).thenReturn(true);
        when(ops.listContainers(false)).thenReturn(List.of());

        service = new DockerService(ops);
        List<ContainerDto> result = service.listContainers();
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void listContainers_mapsDockerContainerToDto() {
        when(ops.ping()).thenReturn(true);

        Container c = mock(Container.class);
        when(c.getId()).thenReturn("abc123def456");
        when(c.getNames()).thenReturn(new String[]{"/jellyfin", "/hopeful_chatelet"});
        when(c.getImage()).thenReturn("jellyfin/jellyfin:10.10.3");
        when(c.getStatus()).thenReturn("Up 5 minutes");
        when(c.getState()).thenReturn("running");
        when(c.getCreated()).thenReturn(1700000000L);
        when(c.getPorts()).thenReturn(new ContainerPort[0]);
        when(ops.listContainers(false)).thenReturn(List.of(c));

        service = new DockerService(ops);
        List<ContainerDto> result = service.listContainers();
        assertEquals(1, result.size());
        ContainerDto dto = result.get(0);
        assertEquals("abc123def456", dto.id());
        assertEquals(List.of("jellyfin", "hopeful_chatelet"), dto.names());
        assertEquals("jellyfin/jellyfin:10.10.3", dto.image());
        assertEquals("Up 5 minutes", dto.status());
        assertEquals("running", dto.state());
        assertEquals(1700000000L, dto.created());
        assertTrue(dto.ports().isEmpty());
    }

    @Test
    void listContainers_passesAllFlag() {
        when(ops.ping()).thenReturn(true);
        when(ops.listContainers(true)).thenReturn(List.of());
        service = new DockerService(ops);

        service.listContainers(true);
        verify(ops).listContainers(true);
    }

    @Test
    void listContainers_includesPortsWhenPresent() {
        when(ops.ping()).thenReturn(true);

        Container c = mock(Container.class);
        when(c.getId()).thenReturn("xyz");
        when(c.getNames()).thenReturn(new String[]{"/caddy"});
        when(c.getImage()).thenReturn("caddy:2");
        when(c.getStatus()).thenReturn("Up 1 hour");
        when(c.getState()).thenReturn("running");
        when(c.getCreated()).thenReturn(0L);

        ContainerPort port = mock(ContainerPort.class);
        when(port.getIp()).thenReturn("0.0.0.0");
        when(port.getPublicPort()).thenReturn(80);
        when(port.getPrivatePort()).thenReturn(80);
        when(port.getType()).thenReturn("tcp");
        when(c.getPorts()).thenReturn(new ContainerPort[]{port});
        when(ops.listContainers(false)).thenReturn(List.of(c));

        service = new DockerService(ops);
        ContainerDto dto = service.listContainers().get(0);
        assertEquals(1, dto.ports().size());
        assertTrue(dto.ports().get(0).contains("80"));
    }

    // ── Lifecycle ops ────────────────────────────────────────────────────────

    @Test
    void startContainer_passesIdToOps() {
        when(ops.ping()).thenReturn(true);
        service = new DockerService(ops);

        service.startContainer("abc123");
        verify(ops).startContainer("abc123");
    }

    @Test
    void stopContainer_defaultsTo10SecondTimeout() {
        when(ops.ping()).thenReturn(true);
        service = new DockerService(ops);

        service.stopContainer("abc123");
        verify(ops).stopContainer("abc123", 10);
    }

    @Test
    void stopContainer_honoursExplicitTimeout() {
        when(ops.ping()).thenReturn(true);
        service = new DockerService(ops);

        service.stopContainer("abc123", 30);
        verify(ops).stopContainer("abc123", 30);
    }

    @Test
    void restartContainer_passesIdToOps() {
        when(ops.ping()).thenReturn(true);
        service = new DockerService(ops);

        service.restartContainer("abc123");
        verify(ops).restartContainer("abc123");
    }

    // ── Logs ────────────────────────────────────────────────────────────────

    @Test
    void getContainerLogs_returnsOpsResult() {
        when(ops.ping()).thenReturn(true);
        when(ops.getContainerLogs("abc123", 100)).thenReturn("line1\nline2\n");
        service = new DockerService(ops);

        String logs = service.getContainerLogs("abc123");
        assertEquals("line1\nline2\n", logs);
    }

    @Test
    void getContainerLogs_passesTailParameter() {
        when(ops.ping()).thenReturn(true);
        when(ops.getContainerLogs("abc123", 500)).thenReturn("");
        service = new DockerService(ops);

        service.getContainerLogs("abc123", 500);
        verify(ops).getContainerLogs("abc123", 500);
    }

    // ── Error propagation ────────────────────────────────────────────────────

    @Test
    void startContainer_propagatesDockerException() {
        when(ops.ping()).thenReturn(true);
        doThrow(new DockerException("boom")).when(ops).startContainer("x");
        service = new DockerService(ops);

        DockerException ex = assertThrows(DockerException.class, () -> service.startContainer("x"));
        assertEquals("boom", ex.getMessage());
    }

    @Test
    void listContainers_propagatesDockerException() {
        when(ops.ping()).thenReturn(true);
        when(ops.listContainers(false)).thenThrow(new DockerException("boom"));
        service = new DockerService(ops);

        assertThrows(DockerException.class, () -> service.listContainers());
    }
}
