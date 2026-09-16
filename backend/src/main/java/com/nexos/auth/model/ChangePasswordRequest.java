package com.nexos.auth.model;

public record ChangePasswordRequest(String currentPassword, String newPassword) {}
