FROM eclipse-temurin:21.0.9_10-jdk-alpine@sha256:9beec3237cb1488f6fb4b584cbead82a0344569f5115c783a42c310126d5f366 AS build
WORKDIR /app
COPY . .
RUN ./mvnw -B -ntp verify

FROM eclipse-temurin:21.0.9_10-jre-alpine@sha256:08eecc477dbe3f2e33daac27f36e41daf7f4ec51d2f3396006e54fa41832c74c
WORKDIR /app
COPY --from=build /app/target/finguard-api-0.1.0.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
