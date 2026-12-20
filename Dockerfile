# ==============================================================================
# Cooper Pay Payment Gateway API — Google Cloud Run Production Dockerfile
# Multi-stage build using Eclipse Temurin JDK 21 (compatible with Gradle 9.6)
# and a minimal, non-root JRE 21 Alpine runtime image.
# ==============================================================================

FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

# Copy Gradle wrapper & build scripts first for better Docker layer caching
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY shared/build.gradle.kts ./shared/build.gradle.kts
COPY gateway-api/build.gradle.kts ./gateway-api/build.gradle.kts

RUN sed -i 's/\r$//' ./gradlew && chmod +x ./gradlew && ./gradlew --version --no-daemon

# Copy source code and build runnable distribution
COPY shared ./shared
COPY gateway-api ./gateway-api

RUN ./gradlew :gateway-api:installDist --no-daemon -x test

# ==============================================================================
# Runtime Stage
# ==============================================================================
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Create non-root user for Cloud Run security best practices
RUN addgroup -S cooperpay && adduser -S cooperpay -G cooperpay \
    && mkdir -p /app/data /tmp \
    && chown -R cooperpay:cooperpay /app

COPY --from=build --chown=cooperpay:cooperpay /workspace/gateway-api/build/install/gateway-api /app

USER cooperpay

# Google Cloud Run injects PORT (default 8080)
ENV COOPER_PAY_HOST=0.0.0.0
ENV PORT=8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError"

EXPOSE 8080

ENTRYPOINT ["/app/bin/gateway-api"]
