package com.nexos.common;

import lombok.Getter;

@Getter
public class ApiError {
    private final String timestamp;
    private final int status;
    private final String error;
    private final String message;
    private final String path;

    public ApiError(int status, String error, String message, String path) {
        this.timestamp = java.time.Instant.now().toString();
        this.status = status;
        this.error = error;
        this.message = message;
        this.path = path;
    }

    public static ApiError of(int status, String error, String message, String path) {
        return new ApiError(status, error, message, path);
    }
}