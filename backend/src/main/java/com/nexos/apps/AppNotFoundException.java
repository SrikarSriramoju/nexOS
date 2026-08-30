package com.nexos.apps;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Thrown when an app referenced by id does not exist in the catalog
 * or is not installed. Maps to HTTP 404 via GlobalExceptionHandler.
 */
public class AppNotFoundException extends RuntimeException {
    public AppNotFoundException(String message) {
        super(message);
    }
}
