# syntax=docker/dockerfile:1
# One Dockerfile for every backend service. Build with the service and the port it listens on
# (as in deploy/helm/services/<service>.yaml):
#   docker build --build-arg SERVICE=auth-service --build-arg PORT=8081 -t microlift/auth-service backend/

FROM maven:3.9-eclipse-temurin-21 AS build
ARG SERVICE
WORKDIR /workspace
COPY . .
# The Maven repository is kept in a build cache, so dependencies download once.
RUN --mount=type=cache,target=/root/.m2 \
    test -n "$SERVICE" \
    && mvn -B -q -pl "$SERVICE" -am -DskipTests package \
    && cp "$SERVICE"/target/"$SERVICE"-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-alpine
ARG PORT
# No service writes to its own disk: uploaded files live in object storage. The jar belongs to
# root and can only be read, so the running service cannot change its own code. The user is
# given by number, so Kubernetes can check that it is not root (runAsNonRoot). Security fixes
# released since the base image was published are installed here; the pipeline's image scan
# fails on any that are still missing.
RUN test -n "$PORT" \
    && apk upgrade --no-cache \
    && addgroup -S -g 10001 app \
    && adduser -S -D -H -u 10001 -G app app
WORKDIR /app
COPY --from=build --chmod=0444 /workspace/app.jar app.jar
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError" \
    MICROLIFT_DEFAULT_PORT=${PORT}
# The service's own port, and the management port (health, metrics for Prometheus).
EXPOSE ${PORT} 9464
# For Docker and Compose; Kubernetes uses the chart's probes instead. Readiness answers on the
# service's own port (/readyz), which follows the same settings as the service (PORT, then
# SERVER_PORT, then its own default). Checked every 5 s while starting; failures in the first
# 5 minutes do not count, as a start on a busy machine can take that long.
HEALTHCHECK --interval=10s --timeout=5s --start-period=5m --start-interval=5s --retries=6 \
    CMD wget -qO- "http://127.0.0.1:${PORT:-${SERVER_PORT:-$MICROLIFT_DEFAULT_PORT}}/readyz" | grep -q UP || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
