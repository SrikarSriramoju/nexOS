package com.nexos.docker;

/**
 * Thrown by DockerService when the Docker Engine is unreachable, the request
 * is invalid, or a referenced container does not exist. The GlobalExceptionHandler
 * maps this to a 5xx with a sanitized message; the underlying cause is logged
 * server-side only.
 */
public class DockerException extends RuntimeException {

    public DockerException(String message) {
        super(message);
    }

    public DockerException(String message, Throwable cause) {
        super(message, cause);
    }
}
