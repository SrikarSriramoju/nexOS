package com.nexos.files.exception;

/** Raised when a normal file-manager operation targets a hidden path. */
public class HiddenFileAccessException extends RuntimeException {
    public HiddenFileAccessException() {
        super("File not found");
    }
}
