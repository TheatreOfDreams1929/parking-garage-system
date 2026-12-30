# Build:  mvn -B package -DskipTests   (or let CI build the jar)
# Image:  docker build -t parking-garage-system .
# Run:    docker run -p 8080:8080 parking-garage-system
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
# Run as a non-root user
RUN addgroup -S app && adduser -S app -G app
USER app
COPY target/parking-garage-system-*.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
