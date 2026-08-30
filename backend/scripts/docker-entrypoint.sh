#!/bin/sh
# Docker entrypoint: runs as root, sets up docker group, then execs as the app user.

set -e

# App user is the host user (passed via build arg UID, default 1000)
APP_USER=${APP_USER:-ubuntu}
APP_UID=${APP_UID:-1000}
APP_GID=${APP_GID:-1000}

# Ensure the app user exists (the eclipse-temurin image ships with 'ubuntu' by default)
if ! id "$APP_USER" >/dev/null 2>&1; then
    echo "[entrypoint] Creating user $APP_USER with UID $APP_UID"
    groupadd -g "$APP_GID" "$APP_USER" 2>/dev/null || true
    useradd -u "$APP_UID" -g "$APP_GID" -m -s /bin/bash "$APP_USER" 2>/dev/null || true
fi

if [ -S /var/run/docker.sock ]; then
    DOCKER_GID=$(stat -c '%g' /var/run/docker.sock)
    echo "[entrypoint] Docker socket found with GID: $DOCKER_GID"

    # Create the docker group with the socket's GID (idempotent)
    if ! getent group "$DOCKER_GID" >/dev/null 2>&1; then
        groupadd -g "$DOCKER_GID" docker
        echo "[entrypoint] Created docker group with GID $DOCKER_GID"
    fi

    # Add the app user to the docker group
    usermod -a -G docker "$APP_USER"
    echo "[entrypoint] Added user $APP_USER to docker group"
fi

# Make /DATA writable by the app user
chown -R "$APP_USER" /DATA 2>/dev/null || true

# Switch to the app user and exec the CMD
echo "[entrypoint] Starting as user $APP_USER"
exec runuser -u "$APP_USER" -- "$@"