# Multi-stage Dockerfile for url-service (build context: repo root)
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

COPY pom.xml ./
COPY url-service/pom.xml url-service/pom.xml
COPY auth-service/pom.xml auth-service/pom.xml
COPY analytics-service/pom.xml analytics-service/pom.xml
COPY api-gateway/pom.xml api-gateway/pom.xml
RUN mvn -pl url-service -am dependency:go-offline -B

COPY url-service/src url-service/src
RUN mvn -pl url-service -am package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
WORKDIR /app
COPY --from=build /workspace/url-service/target/url-service-*.jar app.jar
RUN chown appuser:appgroup app.jar

USER appuser
EXPOSE 8082

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8082/actuator/health/readiness | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
