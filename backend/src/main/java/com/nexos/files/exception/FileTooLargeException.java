package com.nexos.files.exception;

/** Raised when an upload exceeds the configured maximum size. */
public class FileTooLargeException extends RuntimeException {
    public FileTooLargeException(long size, long maxBytes) {
        super("File exceeds maximum size of " + maxBytes + " bytes");
    }
}
