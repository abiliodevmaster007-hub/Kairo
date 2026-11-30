# syntax=docker/dockerfile:1

FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /app

COPY kairo/ .
RUN chmod +x ./gradlew
RUN ./gradlew --no-daemon :tools:kairo-cli:installDist

FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

COPY --from=build /app /app

ENV PORT=3030
EXPOSE 3030

CMD ["sh", "-c", "exec ./tools/kairo-cli/build/install/kairo-cli/bin/kairo web --dir /app/examples/login-slice/src/main/res --port ${PORT:-3030}"]
