package com.nexos.files.exception;

import com.nexos.common.ResourceNotFoundException;

/**
 * Thrown when a file or directory inside the sandbox does not exist.
 *
 * Maps to HTTP 404 via GlobalExceptionHandler.
 */
public class FileNotFoundException extends ResourceNotFoundException {

    public FileNotFoundException(String message) {
        super(message);
    }
}