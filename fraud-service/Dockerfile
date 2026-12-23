# syntax=docker/dockerfile:1
# Imagen de fraud-service, con Maven como build tool (migracion BANK-135): mismas 3 etapas, mismas bases por digest,
# mismo invocador de native-image. Solo cambia como se arma la etapa "sources": con el plugin maven de
# Quarkus en vez de quarkusBuild de Gradle, que deja el resultado en target/native-sources en vez de
# build/native-sources (Maven es el build tool de origen de Quarkus para esto). Ver discovery-server/
# Dockerfile para el porque de copiar todos los modulos del reactor.
# Tarda ~8 minutos y necesita ~6 GB de memoria en Docker, igual que el original:
#   docker build -f fraud-service/Dockerfile -t bank-fraud-service:local .

# --- 1. Las fuentes nativas: Quarkus arma la aplicacion y deja el jar y los argumentos de native-image ----------
FROM eclipse-temurin:21-jdk-noble@sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138 AS sources
WORKDIR /src
# Maven 3.10.0, la misma versión que el wrapper (.mvn/wrapper/maven-wrapper.properties), en una capa ANTES del código
# (BANK-134). Antes ./mvnw lo bajaba de Maven Central en la capa del build, que se rehace con cada cambio de código:
# cada corrida de la CI lo pedía una vez por imagen, y en horas de 429 fallaban jobs. Con --checksum, BuildKit usa el
# sha256 como clave de caché y no toca la red si la capa ya está (la caché type=gha de la CI la guarda en cada push a
# main). El sha256 es el del .tar.gz verificado contra el .sha512 que publica Maven Central (BuildKit solo acepta
# sha256). Al subir el wrapper, subir aquí la versión y el checksum (infra/check-maven-version.sh lo revisa)
ADD --checksum=sha256:a46cc51bc74fa23fd267c7a0b9132b146dcf526da60d31aa5174e565632e9e0e \
    https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.10.0/apache-maven-3.10.0-bin.tar.gz /tmp/maven.tar.gz
RUN tar -xzf /tmp/maven.tar.gz -C /opt && rm /tmp/maven.tar.gz \
 && ln -s /opt/apache-maven-3.10.0/bin/mvn /usr/local/bin/mvn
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
RUN --mount=type=cache,target=/root/.m2 mvn -q -pl fraud-service -am package -DskipTests \
    -Dquarkus.native.enabled=true -Dquarkus.native.sources-only=true -Dquarkus.package.jar.enabled=false

# --- 2. El binario: Mandrel 25, la version que pide Quarkus 3.40 (con la biblioteca de clases del JDK 25) -------
FROM quay.io/quarkus/ubi9-quarkus-mandrel-builder-image:jdk-25@sha256:7467abce3f9600687d1da3ddb06d8989cfc417db6db2a410b49d605383ea60ec AS native
COPY --from=sources --chown=quarkus:quarkus /src/fraud-service/target/native-sources /code
WORKDIR /code
# El analisis de native-image es lo que mas memoria usa: 5 GB de heap. Sin comillas a proposito: cada linea de
# native-image.args tiene que llegar como un argumento aparte
# hadolint ignore=SC2046
RUN native-image $(cat native-image.args) -J-Xmx5g

# --- 3. Ejecucion: la imagen minima de Quarkus para binarios nativos (UBI 9: glibc 2.34, la que pide el binario) --
FROM quay.io/quarkus/ubi9-quarkus-micro-image:2.0@sha256:b1df53dc957177b97d4c423b2019556a41e373bf68236ac5526812641f3538ad
WORKDIR /app
COPY --from=native --chown=10001:0 --chmod=0755 /code/fraud-service-0.0.1-SNAPSHOT-runner /app/application
USER 10001
EXPOSE 8085
# La imagen no trae curl ni grep: la readiness se pide con bash solo (/dev/tcp) y se mira la linea de estado
HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8085 && printf 'GET /actuator/health/readiness HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && read -r status <&3 && [[ $status == *' 200 '* ]]"]
ENTRYPOINT ["/app/application"]
