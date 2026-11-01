# Build: compile the one source file.
FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /src
COPY ExchangeSimulator.java .
RUN javac -d /classes ExchangeSimulator.java

# Run: the JRE and the compiled classes, as an unprivileged user.
FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /classes/ ./
USER app
EXPOSE 9876
ENTRYPOINT ["java", "-cp", "/app", "ExchangeSimulator"]
