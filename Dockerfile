# syntax=docker/dockerfile:1

FROM gradle:8.10.2-jdk17-jammy AS build
USER root
WORKDIR /app

COPY kairo/ .
RUN chmod +x ./gradlew && \
    if [ -f gradle/wrapper/gradle-wrapper.jar ]; then \
      echo "[docker-build] Using Gradle wrapper JAR"; \
    else \
      echo "[docker-build] gradle-wrapper.jar not found; using system Gradle: $(gradle --version | head -n 3)"; \
    fi && \
    ./gradlew --no-daemon --console=plain --info --stacktrace :tools:kairo-cli:installDist && \
    ls -la ./tools/kairo-cli/build/install/kairo-cli/bin/

FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

COPY --from=build /app /app

ENV PORT=3030
EXPOSE 3030

CMD ["sh", "-c", "echo \"[docker-runtime] Starting Kairo Web on port ${PORT:-3030}\" && exec ./tools/kairo-cli/build/install/kairo-cli/bin/kairo web --dir /app/examples/login-slice/src/main/res --port ${PORT:-3030}"]
