package com.nexos.auth.model;

public record SetupStatusResponse(boolean initialized, String serverName, String filesystemRoot) {}