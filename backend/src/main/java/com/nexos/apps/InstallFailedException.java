package com.nexos.apps;

/**
 * Thrown by AppInstallerService when an install fails after partial progress
 * (image pulled, container created, etc). The cause should be inspected for
 * the underlying error. Logged at ERROR by GlobalExceptionHandler; mapped to 500.
 */
public class InstallFailedException extends RuntimeException {
    public InstallFailedException(String message) {
        super(message);
    }

    public InstallFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
