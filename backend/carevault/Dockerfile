# ==============================================================================
# FamCura AI Backend — Multi-stage Production Dockerfile for Render
# Build context / Root Directory: backend/carevault
# ==============================================================================

# ---------- Stage 1: Build executable Spring Boot JAR ----------
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

# Copy Maven wrapper and POM first to leverage Docker layer caching
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

# Copy application source and build (tests run in CI/locally; skip here for fast image builds)
COPY src/ src/
RUN ./mvnw -B -DskipTests clean package

# ---------- Stage 2: Minimal JRE Runtime ----------
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Install CA certificates required for TiDB Cloud Serverless TLS/SSL verification
RUN apk add --no-cache ca-certificates

# Run as a non-root user for security
RUN addgroup -S famcura && adduser -S famcura -G famcura \
    && mkdir -p /app/uploads \
    && chown -R famcura:famcura /app

COPY --from=build --chown=famcura:famcura /app/target/famcura-*.jar /app/app.jar

USER famcura

# Render injects $PORT automatically; fall back to SERVER_PORT or 8080 locally
ENV SERVER_PORT=8080
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:TieredStopAtLevel=1 -Djava.security.egd=file:/dev/./urandom -Dserver.port=${PORT:-${SERVER_PORT:-8080}} -jar /app/app.jar"]
