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

# Install the unprivileged "nexos" user — the Spring Boot process MUST
# never run as root. Per security architecture doc 4 §1.
RUN groupadd -g 1000 nexos && \
    useradd -m -u 1000 -g nexos -s /bin/bash nexos

# Create /DATA directory owned by nexos
RUN mkdir -p /DATA && chown -R nexos:nexos /DATA

COPY --from=backend-build /app/backend/target/*.jar /app/nexos.jar
RUN chown nexos:nexos /app/nexos.jar

USER nexos
EXPOSE 8080
ENV NEXOS_FILESYSTEM_ROOT=/DATA \
    NEXOS_JWT_SECRET=changeme-in-prod-use-64-char-random-secret-here

ENTRYPOINT ["java", "-jar", "/app/nexos.jar"]
