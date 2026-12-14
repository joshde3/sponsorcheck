# One image for both Railway services (DECISIONS.md D34):
#   API service:    no extra variables, serves /v1/check on $PORT
#   import service: SPONSORCHECK_IMPORT_SOURCE=GB and SPRING_MAIN_WEB_APPLICATION_TYPE=none,
#                   runs one import and exits (D3)

# Build stage: the JDK and Gradle stay here and never reach the runtime image.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# Build files first, so the dependency download is cached until they change.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon -q > /dev/null
COPY src src
# Tests run in CI with a real Postgres; the image build has no database (D17).
RUN ./gradlew bootJar --no-daemon -x test

# Runtime stage: JRE only, non-root user.
FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home app
WORKDIR /app
COPY --from=build /src/build/libs/*.jar app.jar
USER app
# The JVM reads JAVA_TOOL_OPTIONS by itself. A fixed small heap keeps the Railway bill
# predictable: the container reports the plan's memory ceiling, not what we want to pay for.
# Override it as a Railway variable if the import ever needs more.
ENV JAVA_TOOL_OPTIONS="-Xmx320m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
