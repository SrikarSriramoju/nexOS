package com.nexos.docker;

import java.util.List;

/**
 * JSON shape returned by GET /api/docker/containers.
 * Intentionally flat — the frontend only needs a handful of fields.
 *
 * @param id        container ID (12-char short ID, or full ID)
 * @param names     list of container names (without leading "/")
 * @param image     image name:tag the container was created from
 * @param status    human-readable status string from Docker (e.g. "Up 5 minutes")
 * @param state     lifecycle state ("running", "exited", "paused", "created", …)
 * @param created   epoch-seconds when the container was created
 * @param ports     list of port mappings in the form "0.0.0.0:8080->80/tcp"
 */
public record ContainerDto(
        String id,
        List<String> names,
        String image,
        String status,
        String state,
        long created,
        List<String> ports
) {}
