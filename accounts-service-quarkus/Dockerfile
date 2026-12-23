# syntax=docker/dockerfile:1
# Imagen de accounts-service-quarkus, con Maven como build tool (migracion BANK-111). El plugin de Quarkus para Maven
# deja la aplicacion en target/quarkus-app (fast-jar), el mismo formato y capas que quarkusBuild de Gradle.
# Ver discovery-server/Dockerfile para el porque de copiar todos los modulos del reactor.
#   docker build -f accounts-service-quarkus/Dockerfile -t bank-accounts-service-quarkus:local .

# --- Construccion ---------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-noble@sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138 AS build
WORKDIR /src
COPY mvnw mvnw
COPY .mvn .mvn
COPY pom.xml pom.xml
COPY platform-bom platform-bom
COPY contracts contracts
COPY config-server config-server
COPY discovery-server discovery-server
COPY ledger-service ledger-service
COPY customers-service customers-service
COPY accounts-service accounts-service
COPY notifications-service notifications-service
COPY api-gateway api-gateway
COPY accounts-service-quarkus accounts-service-quarkus
COPY fraud-service fraud-service
COPY activity-service activity-service
WORKDIR /src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -pl accounts-service-quarkus -am package -DskipTests

# --- Ejecucion ------------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25
RUN groupadd --system --gid 10001 bank && useradd --system --uid 10001 --gid bank --no-create-home bank
WORKDIR /app
COPY --from=build /src/accounts-service-quarkus/target/quarkus-app/lib/ ./lib/
COPY --from=build /src/accounts-service-quarkus/target/quarkus-app/quarkus-run.jar ./
COPY --from=build /src/accounts-service-quarkus/target/quarkus-app/quarkus/ ./quarkus/
COPY --from=build /src/accounts-service-quarkus/target/quarkus-app/app/ ./app/
USER 10001
EXPOSE 8084
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=3 \
  CMD ["curl", "-fsS", "-o", "/dev/null", "http://localhost:8084/actuator/health/readiness"]
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
