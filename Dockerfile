# ==============================================================================
# Cooper Pay Payment Gateway API — Google Cloud Run Production Dockerfile
# Multi-stage build using Eclipse Temurin JDK 21 (Debian glibc) and lean JRE 21.
# ==============================================================================

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Copy Gradle wrapper & project files (CRLF-safe for Windows repos)
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY shared ./shared
COPY gateway-api ./gateway-api

RUN sed -i 's/\r$//' ./gradlew \
    && chmod +x ./gradlew \
    && ./gradlew :gateway-api:installDist --no-daemon --no-configuration-cache -x test \
       -Dorg.gradle.jvmargs="-Xmx1536m -XX:MaxMetaspaceSize=512m"

# ==============================================================================
# Runtime Stage
# ==============================================================================
FROM eclipse-temurin:21-jre
WORKDIR /app

# Create non-root user for Cloud Run security best practices
RUN groupadd -r cooperpay && useradd -r -g cooperpay cooperpay \
    && mkdir -p /app/lib /tmp \
    && chown -R cooperpay:cooperpay /app

COPY --from=build --chown=cooperpay:cooperpay /workspace/gateway-api/build/install/gateway-api/lib /app/lib

USER cooperpay

# Google Cloud Run injects PORT (default 8080)
ENV COOPER_PAY_HOST=0.0.0.0
ENV PORT=8080

EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+UseG1GC", "-XX:+ExitOnOutOfMemoryError", "-cp", "/app/lib/*", "com.cooperpay.gateway.ApplicationKt"]
