# Dónde se cablea un módulo nuevo (fuera de su carpeta)

Sacado del diff real de E16: BANK-124 (esqueleto de activity-service) tocó 33 archivos fuera del módulo; BANK-125..128
agregaron los de Kafka, gateway y E2E. `scripts/check-wiring.py <svc> [--gateway]` revisa cada línea de esta tabla
que se puede revisar con texto; lo que dice "a mano" no.

En cada archivo, **copia el bloque de activity-service** (o de la plantilla elegida) y adáptalo: el comentario de
cada bloque explica el porqué, y el del nuevo debe explicar el suyo con su número de ticket.

## Siempre

| Archivo | Qué | Por qué |
|---|---|---|
| `pom.xml` (raíz) | `<module><svc></module>` | Sin eso Maven no lo construye |
| `.github/workflows/ci.yml`, job `test` | `- <svc>` en `matrix.module` | Pruebas + artefacto de cobertura para Sonar |
| `sonar-project.properties` | En `sonar.modules` y su bloque `<svc>.sonar.*` (sources, tests, binaries, jacoco en `../sonar-inputs/sonar-<svc>/...`) | El job sonar arma un solo análisis con todos los módulos |
| `.github/dependabot.yml`, `maven` | `- /<svc>` | Avisos de versiones vulnerables del pom del módulo |
| `.github/dependabot.yml`, `docker` | `- /<svc>` | El digest de las imágenes base del Dockerfile |
| `.dockerignore` | `!<svc>` | El contexto de build es una lista blanca: sin esto la carpeta no entra |
| **Todos** los `*/Dockerfile*` que tienen `COPY contracts contracts` (hoy 11) | `COPY <svc> <svc>` | Maven lee el reactor entero aunque empaquete uno con `-pl`: un `<module>` sin carpeta rompe el build de **todas** las imágenes |
| `config-repo/<svc>.yml` | Lo que cambia por entorno | config-server; en contenedores llegan las variables del compose |
| `README.md` | Su sección (puerto, cómo correrlo, decisiones) y la fila del mapa de puertos | Documentación viva del repo |
| `Jenkinsfile` | En la matriz `MODULE` de Pruebas y en la lista del `unstash` de Sonar (y en la matriz `SERVICE` de Imágenes si tiene imagen JVM) | La misma CI para Jenkins (BANK-89); se quedó sin ledger ni activity hasta BANK-133 |

## Si tiene base propia

| Archivo | Qué |
|---|---|
| `infra/postgres/init.sql` | `CREATE ROLE <db> LOGIN PASSWORD '<db>-local'`, `CREATE DATABASE <db> OWNER <db>`, `REVOKE ALL ... FROM PUBLIC` |
| `config-repo/<svc>.yml` | `DB_NAME:<db>`; si es reactiva, la URL `reactive` además de la `jdbc` |
| `src/main/resources/db/migration/V1__*.sql` | Flyway, `migrate-at-start=true` |

`init.sql` solo corre cuando el volumen de Postgres está vacío: en un entorno local que ya existe hay que crear la base
a mano (`docker exec bank-postgres psql -U postgres -c ...`) o recrear el volumen, **lo que borra los datos locales:
pregunta antes**.

## Si consume Kafka

| Archivo | Qué |
|---|---|
| `infra/kafka/create-topics.sh` | `create <su-DLT> 3` (y los topics nuevos que publique) |
| `infra/docker-compose.yml` | `depends_on: kafka-init: {condition: service_completed_successfully}` |
| `config-repo/<svc>.yml` | `kafka.bootstrap.servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9094}` |

En el entorno local que ya corre, el topic nuevo se crea volviendo a correr `kafka-init` (es idempotente,
`--if-not-exists`): `infra/start-local.sh` lo hace en cada arranque.

## Si tiene imagen JVM (corre en el stack)

| Archivo | Qué |
|---|---|
| `.github/workflows/ci.yml`, job `images` | `- <svc>` en `matrix.service` (hadolint, usuario, HEALTHCHECK, Trivy) |
| `.github/workflows/ci.yml`, job `e2e` | En el `for service in ...` que construye las imágenes |
| `infra/build-images.sh` | En `SERVICES=(...)` |
| `infra/scan-images.sh` | `bank-<svc>:local` |
| `infra/docker-compose.yml` | El servicio con `<<: *servicio`, `mem_limit`, `environment` (`AUTH_JWKS_URI`, URLs de otros servicios), `depends_on` |
| `infra/stop-local.sh` | En el `rm --stop --force` de los contenedores |
| `infra/start-local.sh` | En el mensaje del modo `--containers` (cosmético) |

## Si tiene imagen nativa

| Archivo | Qué |
|---|---|
| `.github/workflows/native.yml` | `- <svc>/**` en `paths` de `pull_request` y `push`, y en `matrix.service` |
| `infra/docker-compose.yml` | Si es **solo** nativo: el servicio en el perfil `native` |

Nunca en el job `images` ni en la E2E si es solo nativo: ~8 min y ~6 GB por build.

## Si se expone por el gateway (`--gateway`)

| Archivo | Qué |
|---|---|
| `config-repo/api-gateway.yml` | La ruta (predicado, `StripPrefix` según el path real del servicio, `RequestRateLimiter` con `userKeyResolver`, `CircuitBreaker` propio y sin contar el 503 que el servicio devuelva a propósito), la instancia en `resilience4j.circuitbreaker.instances` (`*accounts-circuit`) y en `timelimiter.instances` |
| `infra/docker-compose.yml`, servicio `api-gateway` | `<SVC>_SERVICE_URI: http://<svc>:<puerto>` (los Quarkus no se registran en Eureka) |
| `api-gateway/src/test/.../GatewayIntegrationTestSupport.java` | La variable `<SVC>_SERVICE_URI` apuntando al servicio simulado |
| `api-gateway/src/test/.../<Svc>RouteIntegrationTest.java` | Path sin prefijo, mismo token, 401 sin llamar al servicio, circuito propio, balde propio (copia `ActivityRouteIntegrationTest` o `LedgerRouteIntegrationTest`) |
| `tests/e2e/src/test/resources/bank/<algo>.feature` | El camino feliz por el gateway con tokens reales, `retry` si es asíncrono (a mano) |
| `tests/e2e/README.md` | La tabla de escenarios (a mano) |

Que el módulo esté en el loop del job `e2e` hace que su contenedor exista en la CI; que una feature lo use es lo que
lo prueba.
