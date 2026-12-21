# Temporary compilation stage: source and Maven stay out of the final image.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/main ./src/main
RUN mvn -B package

# Independent runtime stage: copy only the packaged Quarkus application.
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build --chown=10001:10001 /build/target/quarkus-app/ ./
USER 10001
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
