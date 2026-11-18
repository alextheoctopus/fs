# syntax=docker/dockerfile:1

# Сборка Kotlin-приложения
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

COPY . .

RUN sed -i 's/\r$//' ./gradlew && chmod +x ./gradlew

RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew installDist --no-daemon


RUN mkdir -p /output && \
    cp build/install/*/lib/*.jar /output/

# Запуск gRPC-сервера
FROM eclipse-temurin:21-jre


WORKDIR /app


COPY --from=build /output/ ./


EXPOSE 9090

ENTRYPOINT ["java", "-cp", "/app/*", "com.itmo.featurestore.FeatureStoreServerKt"]



