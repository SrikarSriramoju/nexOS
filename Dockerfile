# Multi-stage Dockerfile for NexOS
# - Stage 1: build the React frontend
# - Stage 2: build the Spring Boot jar (with the React app embedded)
# - Stage 3: tiny runtime image with the jar

# ---- Frontend build ----
FROM node:22-alpine AS frontend-build
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json* ./
RUN npm ci || npm install
COPY frontend/ ./
RUN npm run build

# ---- Backend build ----
FROM eclipse-temurin:25-jdk AS backend-build
WORKDIR /app
COPY backend/ ./backend/
# Copy the built frontend into Spring's static-resources location
COPY --from=frontend-build /app/backend/src/main/resources/static /app/backend/src/main/resources/static
WORKDIR /app/backend
RUN ./mvnw -B -ntp -DskipTests package

# ---- Runtime ----
FROM eclipse-temurin:25-jre
WORKDIR /app

# Copy jar
COPY --from=backend-build /app/backend/target/*.jar /app/nexos.jar

# Create /DATA directory owned by the host user (pass UID/GID at build time)
RUN mkdir -p /DATA && chown -R ${UID:-1000}:${GID:-1000} /DATA

# Install the entrypoint — it must run as root to set up the docker group.
# The entrypoint itself exec's the CMD as the non-root app user.
COPY backend/scripts/docker-entrypoint.sh /docker-entrypoint.sh
RUN chmod +x /docker-entrypoint.sh
ENTRYPOINT ["/docker-entrypoint.sh"]
EXPOSE 8080
ENV NEXOS_FILESYSTEM_ROOT=/DATA \
    NEXOS_JWT_SECRET=changeme-in-prod-use-64-char-random-secret-here

# CMD is passed to the entrypoint as $@ and exec'd
CMD ["java", "-jar", "/app/nexos.jar"]
