# Stage 1: Build Spring Boot fat JAR
FROM maven:3.9.9-eclipse-temurin-17-alpine AS build
WORKDIR /app

# Use Google's Maven Central mirror to avoid HTTP 429 rate limits on shared cloud builders
RUN printf '%s\n' \
  '<settings><mirrors><mirror>' \
  '<id>google-maven-central</id>' \
  '<name>Google Maven Central Mirror</name>' \
  '<url>https://maven-central.storage-download.googleapis.com/maven2/</url>' \
  '<mirrorOf>central</mirrorOf>' \
  '</mirror></mirrors></settings>' > /tmp/settings.xml

COPY pom.xml .
COPY src ./src
RUN mvn -B -s /tmp/settings.xml -Dmaven.artifact.threads=2 clean package -DskipTests

# Stage 2: Minimal JRE runtime
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S krikbuzz && adduser -S krikbuzz -G krikbuzz
COPY --from=build /app/target/*.jar app.jar
RUN mkdir -p /app/data && chown -R krikbuzz:krikbuzz /app
USER krikbuzz
EXPOSE 8080
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"
HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=3 \
  CMD wget -qO- http://localhost:8080/api/health || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
