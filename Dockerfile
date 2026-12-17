# Stage 1: build the jar. This stage is thrown away, so the final image has no build tools.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Copy the build files first and download dependencies, so this slow step
# is cached and only reruns when the dependencies change, not on every code change.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew --no-daemon dependencies > /dev/null

COPY src src
RUN ./gradlew --no-daemon bootJar -x test

# Stage 2: the small image that actually runs. It has a JRE, not the full JDK.
FROM eclipse-temurin:25-jre
WORKDIR /app

# Don't run as root inside the container.
RUN useradd --system --no-create-home app
USER app

COPY --from=build /workspace/build/libs/*.jar app.jar

# Size the JVM heap from the container's memory limit (Kubernetes will set one).
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
