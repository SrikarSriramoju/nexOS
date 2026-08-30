package com.nexos.docker;

import com.github.dockerjava.api.model.Container;

import java.util.List;

/**
 * Thin adapter that wraps the docker-java fluent API with simple method calls.
 *
 * Why this exists: the docker-java API uses heavy fluent builders ({@code listContainersCmd().withX().exec()}).
 * That's awkward to mock in unit tests. This adapter flattens the calls into
 * normal methods, so tests can supply a stub without deep-stubbing the entire client.
 *
 * Implementations should swallow all exceptions from the underlying client and
 * rethrow as a single {@link DockerException}.
 */
public interface DockerOperations {
    /** True if the engine is reachable. */
    boolean ping();

    /** Lists containers (running only by default). */
    List<Container> listContainers(boolean all);

    /** Starts a container. */
    void startContainer(String id);

    /** Stops a container with the given timeout in seconds. */
    void stopContainer(String id, int timeoutSeconds);

    /** Restarts a container. */
    void restartContainer(String id);

    /**
     * Fetches the last N log lines from a container.
     *
     * @return concatenated log output
     */
    String getContainerLogs(String id, int tail);

    /**
     * Pulls an image from the registry. Throws DockerException on failure.
     * @param imageWithTag e.g. "jellyfin/jellyfin:10.10.3"
     */
    void pullImage(String imageWithTag);

    /**
     * Creates a container from a spec. Throws DockerException on failure.
     * @return the created container ID
     */
    String createContainer(ContainerSpec spec);

    /**
     * Removes a container. If {@code force} is true, also stops it first.
     */
    void removeContainer(String id, boolean force);
}
