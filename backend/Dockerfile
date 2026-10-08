FROM eclipse-temurin:21-jdk

WORKDIR /app

COPY gradlew build.gradle settings.gradle ./
COPY gradle ./gradle
COPY config ./config
COPY src ./src

RUN --mount=type=cache,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon bootJar && cp build/libs/*.jar backend.jar

EXPOSE 8080

CMD ["java", "-jar", "backend.jar"]
