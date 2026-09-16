package com.nexos.files.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeleteRequest(
        @NotBlank(message = "Path must not be empty")
        @Size(max = 200, message = "Path must be at most 200 characters")
        String path,

        boolean recursive
) {}