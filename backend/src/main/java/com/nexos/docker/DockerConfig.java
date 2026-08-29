package com.nexos.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires a docker-java {@link com.github.dockerjava.api.DockerClient} connected
 * to the Docker Engine via the Unix socket at /var/run/docker.sock.
 *
 * The bean is created lazily; connectivity is verified on first call by
 * {@link DockerService}. If the socket is missing, every service method returns
 * a DockerException and {@link DockerService#isAvailable()} reports false.
 */
@Configuration
public class DockerConfig {

    @Bean
    public DockerClient dockerClient() {
        DockerClientConfig config = DefaultDockerClientConfig
                .createDefaultConfigBuilder()
                .withDockerHost("unix:///var/run/docker.sock")
                .withDockerTlsVerify(false)
                .build();
        return DockerClientImpl.getInstance(config);
    }
}
