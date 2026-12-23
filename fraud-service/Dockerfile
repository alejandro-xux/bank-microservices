# syntax=docker/dockerfile:1
# Imagen de fraud-service, con Maven como build tool (migracion BANK-111): mismas 3 etapas, mismas bases por digest,
# mismo invocador de native-image. Solo cambia como se arma la etapa "sources": con el plugin maven de
# Quarkus en vez de quarkusBuild de Gradle, que deja el resultado en target/native-sources en vez de
# build/native-sources (Maven es el build tool de origen de Quarkus para esto). Ver discovery-server/
# Dockerfile para el porque de copiar todos los modulos del reactor.
# Tarda ~8 minutos y necesita ~6 GB de memoria en Docker, igual que el original:
#   docker build -f fraud-service/Dockerfile -t bank-fraud-service:local .

# --- 1. Las fuentes nativas: Quarkus arma la aplicacion y deja el jar y los argumentos de native-image ----------
FROM eclipse-temurin:21-jdk-noble@sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138 AS sources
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
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -pl fraud-service -am package -DskipTests \
    -Dquarkus.native.enabled=true -Dquarkus.native.sources-only=true -Dquarkus.package.jar.enabled=false

# --- 2. El binario: Mandrel 25, la version que pide Quarkus 3.40 (con la biblioteca de clases del JDK 25) -------
FROM quay.io/quarkus/ubi9-quarkus-mandrel-builder-image:jdk-25@sha256:bfea64bfc6e86d4bbb8f301ac227a4da08e5778c8d3b93b1e10ef3c35d16e32c AS native
COPY --from=sources --chown=quarkus:quarkus /src/fraud-service/target/native-sources /code
WORKDIR /code
# El analisis de native-image es lo que mas memoria usa: 5 GB de heap. Sin comillas a proposito: cada linea de
# native-image.args tiene que llegar como un argumento aparte
# hadolint ignore=SC2046
RUN native-image $(cat native-image.args) -J-Xmx5g

# --- 3. Ejecucion: la imagen minima de Quarkus para binarios nativos (UBI 9: glibc 2.34, la que pide el binario) --
FROM quay.io/quarkus/ubi9-quarkus-micro-image:2.0@sha256:1c719f166a37f33b92025b0120e668481a73a544938903cae29f5d96bbf8b33b
WORKDIR /app
COPY --from=native --chown=10001:0 --chmod=0755 /code/fraud-service-0.0.1-SNAPSHOT-runner /app/application
USER 10001
EXPOSE 8085
# La imagen no trae curl ni grep: la readiness se pide con bash solo (/dev/tcp) y se mira la linea de estado
HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8085 && printf 'GET /actuator/health/readiness HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && read -r status <&3 && [[ $status == *' 200 '* ]]"]
ENTRYPOINT ["/app/application"]
