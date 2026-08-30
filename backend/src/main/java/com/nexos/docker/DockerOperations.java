package com.nexos.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.Container;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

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
interface DockerOperations {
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
}

/** Default implementation backed by docker-java. */
@Component
class DockerClientOperations implements DockerOperations {

    private static final Logger log = LoggerFactory.getLogger(DockerClientOperations.class);

    private final DockerClient docker;

    DockerClientOperations(DockerClient docker) {
        this.docker = docker;
    }

    @Override
    public boolean ping() {
        try {
            docker.listContainersCmd().withShowAll(false).exec();
            return true;
        } catch (Exception e) {
            log.warn("Docker ping failed: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public List<Container> listContainers(boolean all) {
        try {
            return docker.listContainersCmd().withShowAll(all).exec();
        } catch (Exception e) {
            throw new DockerException("Failed to list containers", e);
        }
    }

    @Override
    public void startContainer(String id) {
        try {
            docker.startContainerCmd(id).exec();
            log.info("Container started: {}", id);
        } catch (Exception e) {
            throw new DockerException("Failed to start container " + id, e);
        }
    }

    @Override
    public void stopContainer(String id, int timeoutSeconds) {
        try {
            docker.stopContainerCmd(id).withTimeout(timeoutSeconds).exec();
            log.info("Container stopped: {}", id);
        } catch (Exception e) {
            throw new DockerException("Failed to stop container " + id, e);
        }
    }

    @Override
    public void restartContainer(String id) {
        try {
            docker.restartContainerCmd(id).withTimeout(10).exec();
            log.info("Container restarted: {}", id);
        } catch (Exception e) {
            throw new DockerException("Failed to restart container " + id, e);
        }
    }

    @Override
    public String getContainerLogs(String id, int tail) {
        try {
            StringBuilderLogFrameCallback callback = new StringBuilderLogFrameCallback();
            docker.logContainerCmd(id)
                    .withStdOut(true)
                    .withStdErr(true)
                    .withTail(tail)
                    .withTimestamps(false)
                    .withFollowStream(false)
                    .exec(callback)
                    .awaitCompletion(30, TimeUnit.SECONDS);
            return callback.toString();
        } catch (Exception e) {
            throw new DockerException("Failed to fetch logs for container " + id, e);
        }
    }
}
