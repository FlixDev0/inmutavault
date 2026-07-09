# --- Build stage: compile the application with Maven ---
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app
COPY pom.xml .
COPY src ./src

# Download dependencies separately first to leverage Docker layer caching —
# if only source code changes, dependencies aren't re-downloaded every build.
RUN mvn dependency:go-offline -B

RUN mvn clean package -DskipTests

# --- Runtime stage: minimal image with just the JRE and the built jar ---
FROM eclipse-temurin:21-jre

# Install the Docker CLI so this container can invoke `docker exec` against
# the host's Docker daemon via the mounted socket. We only need the client
# binary, not a full Docker daemon inside this container.
RUN apt-get update && \
    apt-get install -y --no-install-recommends docker.io && \
    rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-Duser.timezone=America/Santiago", "-jar", "app.jar"]
