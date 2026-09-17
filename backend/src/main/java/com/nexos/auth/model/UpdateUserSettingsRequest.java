package com.nexos.auth.model;

public record UpdateUserSettingsRequest(
        String username,
        String currentPassword,
        String newPassword) {
}
