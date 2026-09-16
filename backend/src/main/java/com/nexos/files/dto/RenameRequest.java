package com.nexos.files.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameRequest(
        @NotBlank(message = "Source path must not be empty")
        @Size(max = 200, message = "Source path must be at most 200 characters")
        String from,

        @NotBlank(message = "Destination path must not be empty")
        @Size(max = 200, message = "Destination path must be at most 200 characters")
        String to

) {}