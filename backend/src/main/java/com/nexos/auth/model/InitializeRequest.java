package com.nexos.auth.model;

public record InitializeRequest(String serverName, String username, String password, String filesystemRoot) {}