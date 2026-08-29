package com.nexos.auth.model;

public record LoginResponse(Long id, String username, String role, String accessToken) {}