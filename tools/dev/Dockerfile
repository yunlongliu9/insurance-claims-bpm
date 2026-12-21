# Java and Maven remain available to compile the source mounted at /app.
FROM maven:3.9-eclipse-temurin-17

WORKDIR /app

EXPOSE 8081

# Quarkus development mode recompiles mounted source changes on subsequent requests.
CMD ["mvn", "quarkus:dev", "-Dquarkus.http.host=0.0.0.0"]
