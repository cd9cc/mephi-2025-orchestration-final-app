# syntax=docker/dockerfile:1

# ---------- stage 1: build the layered jar and a minimal JRE ----------
FROM maven:3.9-eclipse-temurin-21-alpine AS builder

RUN apk add --no-cache python3

WORKDIR /build

# Cache dependencies in a separate layer.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package \
    && java -Djarmode=tools -jar target/sentiment-api-1.0.0.jar extract \
         --layers --launcher --destination /build/extracted

# Minimal jlink runtime (~47 MB). java.desktop is trimmed to java.beans
# because Spring Boot's binder only needs that package; build-time module
# hashes are stripped so jlink accepts the trimmed module. See
# docker/build-minimal-jre.sh for details.
COPY docker/build-minimal-jre.sh docker/make-minimal-desktop.py docker/strip-module-hashes.py /tmp/
RUN chmod +x /tmp/build-minimal-jre.sh \
    && /tmp/build-minimal-jre.sh /opt/jre

# ---------- stage 2: tiny runtime ----------
FROM alpine:3.24

RUN addgroup -S -g 10001 app \
    && adduser -S -u 10001 -G app -h /app app

COPY --from=builder /opt/jre /opt/jre

WORKDIR /app

COPY --from=builder --chown=10001:10001 /build/extracted/dependencies/ ./
COPY --from=builder --chown=10001:10001 /build/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=10001:10001 /build/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=10001:10001 /build/extracted/application/ ./

ENV PATH="/opt/jre/bin:${PATH}" \
    JAVA_TOOL_OPTIONS=""

USER 10001:10001

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+UseSerialGC", "org.springframework.boot.loader.launch.JarLauncher"]
