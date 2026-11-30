FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /app
COPY kairo/ .
RUN chmod +x gradlew
RUN ./gradlew :tools:kairo-cli:installDist --no-daemon

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
COPY --from=build /app /app

ENV PORT=3030
EXPOSE 3030

CMD ["sh", "-c", "./tools/kairo-cli/build/install/kairo-cli/bin/kairo web --dir examples/login-slice/src/main/res --port ${PORT}"]
