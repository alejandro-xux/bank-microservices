# syntax=docker/dockerfile:1
# Imagen de discovery-server, con Maven como build tool (migracion BANK-111). Las mismas reglas que las demas
# imagenes: dos etapas, bases fijadas por digest, usuario 10001 y HEALTHCHECK. Desde la raiz del repo:
#   docker build -f discovery-server/Dockerfile -t bank-discovery-server:local .

# --- Construccion ---------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-noble@sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138 AS build
WORKDIR /src
COPY mvnw mvnw
COPY .mvn .mvn
# A diferencia de includeBuild en Gradle, el pom.xml raíz necesita que EXISTAN en disco todos los módulos de
# <modules> para poder resolver el reactor, aunque -pl solo compile uno. Con 10 módulos en el reactor esto
# significa copiar los 10 (no solo los que discovery-server usa): se pierde algo del aislamiento de caché por
# capa que Gradle sí daba (cambiar ledger-service ya no afecta el build de discovery-server, con esto sí) —
# hallazgo real del spike, no un detalle menor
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
# ./mvnw (como gradlew) baja su propia distribución de Maven: la imagen no necesita tenerlo instalado.
# -am construye tambien platform-bom (dependencia del reactor) antes de empaquetar discovery-server. La
# cache de .m2 queda en BuildKit entre construcciones, igual que la de Gradle
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -pl discovery-server -am package -DskipTests \
 && cp discovery-server/target/discovery-server-*.jar /app.jar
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
EXPOSE 8761
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=3 \
  CMD ["curl", "-fsS", "-o", "/dev/null", "http://localhost:8761/actuator/health/readiness"]
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"
ENTRYPOINT ["java", "-jar", "app.jar"]
