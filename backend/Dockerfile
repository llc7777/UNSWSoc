FROM eclipse-temurin:21-jdk AS source

WORKDIR /app
COPY gradlew build.gradle settings.gradle ./
COPY gradle ./gradle
COPY config ./config
COPY src ./src
RUN chmod +x gradlew

FROM source AS test
CMD ["./gradlew", "--no-daemon", "clean", "check", "build"]

FROM source AS build
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar && cp build/libs/*.jar backend.jar

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app
COPY --from=build /app/backend.jar ./backend.jar
COPY docker/healthcheck.sh ./healthcheck.sh
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=3s --timeout=5s --start-period=30s --retries=30 \
    CMD ["bash", "/app/healthcheck.sh"]
CMD ["java", "-jar", "backend.jar"]
