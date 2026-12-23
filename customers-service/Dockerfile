# syntax=docker/dockerfile:1
# Imagen de customers-service, con Maven como build tool (migracion BANK-135). Ver discovery-server/Dockerfile
# para el porque de copiar todos los modulos del reactor (platform-bom, contracts, discovery-server,
# ledger-service) aunque customers-service solo use los dos primeros.
#   docker build -f customers-service/Dockerfile -t bank-customers-service:local .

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
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -pl customers-service -am package -DskipTests \
 && cp customers-service/target/customers-service-*.jar /app.jar
WORKDIR /
RUN java -Djarmode=tools -jar /app.jar extract --layers --destination /extracted

# --- Ejecucion ------------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25
RUN groupadd --system --gid 10001 bank && useradd --system --uid 10001 --gid bank --no-create-home bank
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001
EXPOSE 8081 9091
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=3 \
  CMD ["curl", "-fsS", "-o", "/dev/null", "http://localhost:8081/actuator/health/readiness"]
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"
ENTRYPOINT ["java", "-jar", "app.jar"]
