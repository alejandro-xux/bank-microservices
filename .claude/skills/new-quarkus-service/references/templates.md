# Las tres plantillas Quarkus del repo

Los módulos son la fuente de verdad: este archivo dice **cuál leer** y **qué trampa ya se pagó** en cada uno, no
copia su código. Lee completos el `pom.xml`, `application.properties`, `config-repo/<plantilla>.yml`, el `Dockerfile`
y las clases de prueba de soporte de la plantilla elegida antes de escribir nada.

| | **activity-service** (reactiva) | **accounts-service-quarkus** (imperativa) | **fraud-service** (nativa) |
|---|---|---|---|
| Cuándo | Lee/escribe su base, consume Kafka y expone REST o un stream; el caso por defecto para un servicio nuevo | REST CRUD con entidades JPA y transacciones clásicas | Consumidor Kafka sin API pública, que además se mide en nativo |
| Modelo | Mutiny (`Uni`/`Multi`) de punta a punta; ningún bloqueo en el event loop | Bloqueante, hilos de trabajo | Bloqueante |
| Base | Cliente reactivo `io.vertx.mutiny.sqlclient.Pool` + SQL a mano; JDBC **solo** para Flyway | Hibernate ORM Panache | JDBC puro con `AgroalDataSource` |
| Kafka | `@Incoming` que devuelve `Uni<Void>`, DLT propia | Publica (outbox) | `@Incoming`, DLT propia |
| REST | `quarkus-rest-jackson`, `@RolesAllowed`, ProblemDetail propio; REST Client reactivo hacia otro servicio | `quarkus-rest-jackson` + gRPC hacia customers | Solo health |
| Imagen | JVM (2 etapas) | JVM + `Dockerfile.native` aparte (se mide en native.yml) | Solo nativa (3 etapas, ~8 min, ~6 GB) |
| Corre en el stack | Perfil `app` del compose, E2E | Perfil `app`, E2E (variante quarkus) | Perfil `native`, aparte |
| Puerto | 8087 | 8084 | 8085 |

Puertos ocupados: gateway 8080, customers 8081, accounts 8082, notifications 8083, accounts-quarkus 8084, fraud 8085,
ledger 8086, activity 8087, config 8888, eureka 8761, core-mock 8089. Infra: Redis 6380, Postgres 5433, Kafka 9094,
Keycloak 8180, Mailpit 8025. El siguiente libre es **8088** (pero en BANK-127 se usó para una segunda réplica de
activity en local: confirma con `lsof -i :8088`).

Una combinación que ninguna plantilla cubre (REST público + solo nativo, por ejemplo) es una decisión de diseño
nueva: dila al usuario, no la armes en silencio.

## Comunes a las tres (ya resueltas; no las reabras)

- **pom**: `<parent>` del reactor con `<relativePath>..</relativePath>`, `quarkus.platform.version` 3.40.1 (la misma
  en los tres: Dependabot no sube menores de Quarkus, es una migración planificada), import de `quarkus-bom` y
  `contracts` en `<dependencyManagement>`.
- **Pins de CVEs antes del import de `quarkus-bom`**: en `<dependencyManagement>` gana el **primero** que declara una
  versión, y `quarkus-bom` fija las suyas. activity fija `lz4-java`, `snappy-java` y `guava`. No los copies a ciegas:
  construye la imagen, corre Trivy (`infra/scan-images.sh` o el job `images`) y fija solo lo que Trivy marque
  CRITICAL/HIGH con arreglo. Ojo: una imagen **nativa** esconde los jars a Trivy (BANK-136): fraud tiene las mismas
  versiones vulnerables y Trivy no las ve.
- **Cobertura**: `jacoco-maven-plugin` con `dataFile` `target/jacoco-quarkus.exec` en la fase `test`, más
  `%test.quarkus.jacoco.report-location=target/jacoco-report` y `%test.quarkus.jacoco.reuse-data-file=true`. Nunca
  una ruta `build/` (resto de Gradle). Sonar y `infra/pre-push.sh` leen `target/site/jacoco/jacoco.xml`.
- **Pruebas**: `quarkus.http.test-port=0`. Con 8081 la prueba arranca en el puerto de customers-service; en macOS
  hasta puede convivir con él (uno en `*`, otro en `127.0.0.1`) y pegarle al proceso equivocado sin avisar.
  `quarkus.devservices.enabled=false`: los contenedores los pone un `QuarkusTestResourceLifecycleManager` propio
  (`ActivityTestResource`, `FraudTestResource`) con Testcontainers, y también la llave que firma los tokens
  (`Tokens`), así las pruebas no dependen de Keycloak.
- **Config**: `quarkus.spring-cloud-config` contra el config-server con `fail-fast=true`; lo que cambia por entorno
  va en `config-repo/<servicio>.yml` con `${VARIABLE:valor-local}` (Kafka `localhost:9094`, Postgres `5433`,
  Keycloak `8180`).
- **Seguridad**: resource server OIDC con `discovery-enabled: false`, emisor y `jwks-path` por separado (en
  contenedores el emisor sigue siendo `localhost:8180` pero las claves llegan por `keycloak:8080`, variable
  `AUTH_JWKS_URI` en el compose), roles desde el claim `roles`, `quarkus.http.auth.proactive=false`, solo
  `/actuator/health/*` abierto.
- **Health** en `/actuator/health` (`quarkus.smallrye-health.root-path`): el `HEALTHCHECK` de la imagen y los
  scripts lo esperan ahí.
- **Plugins por coordenadas completas**: `./mvnw -f <svc>/pom.xml io.quarkus:quarkus-maven-plugin:3.40.1:dev`.
  `quarkus:dev` a secas falla en un `~/.m2` sin historial; `-pl <svc> -am` con un goal sin fase lo corre también
  contra el pom raíz agregador.

## activity-service: trampas del modelo reactivo (E16)

- **Dos URLs de la misma base** (spike BANK-123): `quarkus.datasource.jdbc.url` para Flyway y
  `quarkus.datasource.reactive.url` para el resto, con `jdbc=true` y `reactive=true`. La reactiva **no** se deriva de
  la JDBC: sin ella Quarkus desactiva el pool y el servicio no arranca.
- **Idempotencia del consumidor**: `INSERT ... ON CONFLICT DO NOTHING` y mirar `rowCount() == 1`; solo las filas
  nuevas siguen (notificar, contar). Kafka entrega al menos una vez.
- **DLT**: `failure-strategy=dead-letter-queue` con su topic, y el topic creado en `infra/kafka/create-topics.sh`.
  Un evento sin header `event-type` o con payload ilegible → excepción → DLT, sin detener el consumo; un tipo
  desconocido se ignora (versión futura del productor).
- **En paralelo con Mutiny**: `Uni.combine().all().unis(page, count)` para la página y el total.
- **REST Client reactivo** (`quarkus-rest-client`): devolver `Uni<Response>` y mapear el status a mano; con un tipo
  de dominio, un 4xx/5xx llega como `WebApplicationException`. Timeouts cortos (`connect-timeout`, `read-timeout`)
  para responder 503 en vez de colgarse.
- **401 con cuerpo**: `quarkus.security.jaxrs.deny-unannotated-endpoints=true` en vez de una permission HTTP por
  ruta. Por ruta, el 401 sale antes de JAX-RS y sin ProblemDetail.
- **SSE**: `Multi<OutboundSseEvent>` con `Sse.newEventBuilder()`, un ping (`comment`) cada 15 s mezclado con
  `Multi.createBy().merging()`, y `select().first(Duration)` para cerrar el stream cuando vence el token. El 200 sale
  al suscribirse: un 403 lanzado dentro del `Multi` ya no llega ("impossible to send it to client"). Las reglas de
  acceso del stream van en un `@ServerRequestFilter` que devuelve `Uni<Response>`
  (`CurrentIdentityAssociation.getDeferredIdentity()`).
- **N réplicas**: el evento lo consume una sola réplica, pero los streams abiertos están en todas. `pg_notify` en la
  misma transacción del INSERT (solo filas nuevas) y un `PgSubscriber` por réplica que alimenta un
  `BroadcastProcessor`, con `onOverflow().drop()` por cliente.
- **Por el gateway**: el `response-timeout` y el time limiter del circuit breaker de Spring Cloud Gateway miden hasta
  los headers, no el cuerpo: un stream SSE va por la misma ruta con circuito (BANK-128, `ActivityRouteIntegrationTest`).
- **Tipos raros**: `Uni.createFrom().<T>nullItem()` con el tipo explícito en un ternario; montos con
  `@JsonFormat(shape = STRING)` (el contrato del repo manda montos como texto).

## accounts-service-quarkus (Panache, JVM)

Gemelo de accounts-service (Spring) para el canary del gateway (BANK-104): mismo contrato, mismo esquema, header
`X-Served-By`. Lee su `pom.xml` (guava y snappy fijados), el perfil `native` y `Dockerfile.native` (se mide en
native.yml, no corre en el stack), y las pruebas que cuentan SQL (`hibernate-orm.statistics`, sin N+1).

## fraud-service (JDBC, solo nativo)

Lee el perfil `native` completo del `pom.xml` (`build-helper-maven-plugin` para `src/native-test`,
`maven-failsafe-plugin` contra el binario), el `Dockerfile` de 3 etapas y `native.yml`. Lo que anda por reflexión en
JVM y no en nativo sale en `@QuarkusIntegrationTest`, que corre con el perfil prod: lo que necesite la prueba lo pone
el test resource, no `%test`. No entra en el job `images` ni en la E2E: el build nativo no cabe en cada PR.
