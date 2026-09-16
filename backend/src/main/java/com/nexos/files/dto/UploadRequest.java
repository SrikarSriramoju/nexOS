package com.nexos.files.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UploadRequest(
        @NotBlank(message = "Relative path must not be empty")
        @Size(max = 200, message = "Relative path must be at most 200 characters")
        String relativePath,

        @NotBlank(message = "Filename must not be empty")
        @Size(max = 200, message = "Filename must be at most 200 characters")
        String filename

) {}