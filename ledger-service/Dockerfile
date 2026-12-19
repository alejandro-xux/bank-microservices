# syntax=docker/dockerfile:1
# Imagen de ledger-service (E15, BANK-115). Se construye desde la raíz del repo:
#   docker build -f ledger-service/Dockerfile -t bank-ledger-service:local .
# Dos etapas: la primera compila con el JDK y Gradle; la segunda solo lleva el JRE y la aplicación, sin código
# fuente ni Gradle. Las bases van fijadas por digest (como las actions por SHA): la misma receta da la misma imagen

# --- Construcción ---------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-noble@sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138 AS build
WORKDIR /src
COPY gradle gradle
COPY platform-bom platform-bom
COPY ledger-service ledger-service
WORKDIR /src/ledger-service
RUN --mount=type=cache,target=/root/.gradle ./gradlew bootJar --no-daemon -q \
 && cp build/libs/ledger-service-*.jar /app.jar
WORKDIR /
RUN java -Djarmode=tools -jar /app.jar extract --layers --destination /extracted

# --- Ejecución ------------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25
RUN groupadd --system --gid 10001 bank && useradd --system --uid 10001 --gid bank --no-create-home bank
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001
EXPOSE 8086
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=3 \
  CMD ["curl", "-fsS", "-o", "/dev/null", "http://localhost:8086/actuator/health/readiness"]
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"
ENTRYPOINT ["java", "-jar", "app.jar"]
