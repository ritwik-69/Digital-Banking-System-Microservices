FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:17-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/target/*.jar /app/service.jar
USER 10001:10001
EXPOSE 8085
HEALTHCHECK --interval=10s --timeout=4s --start-period=90s --retries=6 CMD curl -fsS http://127.0.0.1:8085/actuator/health/readiness || exit 1
ENTRYPOINT ["java","-jar","/app/service.jar"]
