# ---- Build stage ----
FROM gradle:8.8-jdk17 AS builder
WORKDIR /workspace

# Copy Gradle wrapper & config first for caching
COPY build.gradle.kts settings.gradle.kts gradlew ./
COPY gradle ./gradle

# Make gradlew executable
RUN chmod +x gradlew

# Download dependencies (cached unless build files change)
RUN ./gradlew dependencies --no-daemon || return 0

# Copy source files explicitly (avoids recursive copy of entire directory)
COPY config ./config
COPY extensions ./extensions

# Make gradlew executable
RUN chmod +x gradlew

# Build the fat jar (skip tests for faster builds, remove -x test if you want them)
RUN ./gradlew shadowJar --no-daemon -x test


# ---- Runtime stage ----
# Pin the distro variant so rebuilds stay on the apt-based Jammy image instead of
# inheriting newer default Ubuntu bases that include vulnerable /usr/bin/pebble.
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

# Set default log level (can be overridden at runtime)
ENV LOG_LEVEL=info

# Create a non-root user to run the application
ARG APP_USER=appuser
ARG APP_UID=10100

# Install helper tools, upgrade GnuPG packages for CVE-2025-68973,
# upgrade OpenSSL packages for CVE-2026-45447 (use-after-free in PKCS#7 verification),
# and create non-root user
RUN apt-get update && apt-get install -y --no-install-recommends \
        curl jq \
        dirmngr \
        gnupg \
        gnupg-utils \
        gpg \
        gpg-agent \
        gpgconf \
        gpgsm \
        gpgv \
    && apt-get upgrade -y \
        dirmngr \
        gnupg \
        gnupg-utils \
        gpg \
        gpg-agent \
        gpgconf \
        gpgsm \
        gpgv \
        libssl3 \
        openssl \
    && rm -rf /var/lib/apt/lists/* \
    && addgroup --system "$APP_USER" \
    && adduser \
        --shell /sbin/nologin \
        --disabled-password \
        --gecos "" \
        --ingroup "$APP_USER" \
        --no-create-home \
        --uid "$APP_UID" \
        "$APP_USER"

# Copy only the fat jar and configs from builder
COPY --from=builder /workspace/build/libs/*.jar /app/dataplane.jar

# Ensure application files are owned by non-root user
RUN chown -R "$APP_USER":"$APP_USER" /app

# Drop privileges: run as non-root
USER ${APP_UID}

# Run the jar with config + logging
CMD ["/bin/sh", "-c", "java -jar /app/dataplane.jar --log-level=${LOG_LEVEL}"]
