package com.nexos.files.exception;

/** Raised when an upload uses a blocked file extension. */
public class FileTypeNotAllowedException extends RuntimeException {
    public FileTypeNotAllowedException(String extension) {
        super("File type not allowed: " + extension);
    }
}
