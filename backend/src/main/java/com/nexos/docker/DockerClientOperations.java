package com.nexos.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.Container;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Default {@link DockerOperations} implementation backed by docker-java.
 *
 * Implements the low-level Docker API used by DockerService and AppInstallerService.
 * All exceptions are caught and rethrown as {@link DockerException} so callers can
 * handle a single error type.
 */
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

    @Override
    public void pullImage(String imageWithTag) {
        try {
            log.info("Pulling image: {}", imageWithTag);
            docker.pullImageCmd(imageWithTag)
                    .start()
                    .awaitCompletion();
        } catch (Exception e) {
            throw new DockerException("Failed to pull image " + imageWithTag, e);
        }
    }

    @Override
    public String createContainer(ContainerSpec spec) {
        try {
            com.github.dockerjava.api.model.HostConfig hostConfig = com.github.dockerjava.api.model.HostConfig.newHostConfig();

            // Bind-mount volumes
            if (spec.volumes() != null) {
                List<com.github.dockerjava.api.model.Bind> binds = new ArrayList<>();
                for (var v : spec.volumes()) {
                    binds.add(com.github.dockerjava.api.model.Bind.parse(v.hostPath() + ":" + v.containerPath() + (v.readOnly() ? ":ro" : "")));
                }
                hostConfig.withBinds(binds);
            }

            // Port mapping (publish host ports)
            List<com.github.dockerjava.api.model.ExposedPort> exposedPorts = new ArrayList<>();
            if (spec.ports() != null) {
                List<com.github.dockerjava.api.model.PortBinding> portBindings = new ArrayList<>();
                for (var p : spec.ports()) {
                    com.github.dockerjava.api.model.ExposedPort ep = com.github.dockerjava.api.model.ExposedPort.parse(p.containerPort() + "/" + (p.protocol() != null ? p.protocol() : "tcp"));
                    exposedPorts.add(ep);
                    portBindings.add(new com.github.dockerjava.api.model.PortBinding(com.github.dockerjava.api.model.Ports.Binding.bindPort(p.hostPort()), ep));
                }
                hostConfig.withPortBindings(portBindings);
            }

            // Restart policy
            if (spec.restartPolicy() != null) {
                com.github.dockerjava.api.model.RestartPolicy rp = com.github.dockerjava.api.model.RestartPolicy.parse(spec.restartPolicy());
                hostConfig.withRestartPolicy(rp);
            }

            // Privileged
            hostConfig.withPrivileged(spec.privileged());

            com.github.dockerjava.api.command.CreateContainerCmd cmd = docker.createContainerCmd(spec.image())
                    .withName(spec.name())
                    .withHostConfig(hostConfig);

            // Exposed ports go on the cmd, not hostConfig
            if (!exposedPorts.isEmpty()) {
                cmd.withExposedPorts(exposedPorts);
            }

            // Labels go on the cmd
            if (spec.labels() != null && !spec.labels().isEmpty()) {
                cmd.withLabels(spec.labels());
            }

            if (spec.env() != null && !spec.env().isEmpty()) {
                cmd.withEnv(spec.env().toArray(new String[0]));
            }

            return cmd.exec().getId();
        } catch (Exception e) {
            throw new DockerException("Failed to create container " + spec.name(), e);
        }
    }

    @Override
    public void removeContainer(String id, boolean force) {
        try {
            if (force) {
                try {
                    docker.stopContainerCmd(id).withTimeout(5).exec();
                } catch (Exception ignored) {
                    // already stopped, ignore
                }
            }
            docker.removeContainerCmd(id).withForce(force).exec();
            log.info("Removed container: {}", id);
        } catch (Exception e) {
            throw new DockerException("Failed to remove container " + id, e);
        }
    }
}
