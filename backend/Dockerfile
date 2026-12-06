# syntax=docker/dockerfile:1
# One Dockerfile for every backend service. Build with:
#   docker build --build-arg SERVICE=auth-service -t microlift/auth-service backend/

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
# No service writes to its own disk: uploaded files live in object storage.
RUN addgroup -S app && adduser -S -G app app \
    && mkdir -p /app \
    && chown -R app:app /app
WORKDIR /app
COPY --from=build --chown=app:app /workspace/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
