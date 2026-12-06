# Stage 1: build the jar with Maven (this image is thrown away, only the jar is kept).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
# pom.xml first: dependencies are downloaded in their own layer, reused until pom.xml changes.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
# Tests are not run here: they need Docker (Testcontainers). Run them with ./mvnw verify.
RUN mvn -B -q package -DskipTests

# Stage 2: small runtime image, only a JRE and the jar.
FROM eclipse-temurin:21-jre
WORKDIR /app
# Run as a normal user, not root. The uploads folder must belong to it (the volume is mounted here).
RUN useradd --system --create-home app && mkdir -p /app/uploads && chown app:app /app/uploads
COPY --from=build /build/target/*.jar app.jar
USER app
EXPOSE 8080
# curl is already in the eclipse-temurin image.
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
  CMD curl -fs http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
