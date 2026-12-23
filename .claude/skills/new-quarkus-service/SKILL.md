---
name: new-quarkus-service
description: Genera un nuevo microservicio Quarkus dentro de este repo (bank-microservices) clonando la arquitectura real de activity-service (reactivo, Mutiny), accounts-service-quarkus (Panache) o fraud-service (nativo), lo cablea en los ~20 lugares del repo que lo necesitan (reactor, CI, Sonar, Dependabot, los Dockerfiles de todos los módulos, compose, scripts de infra, Postgres, Kafka, gateway) y lo deja corriendo y probado de verdad, con un script que verifica que no falte nada. Usar SIEMPRE que pidan crear, generar o hacer scaffold de un nuevo microservicio, servicio Quarkus o módulo nuevo del reactor Maven en este proyecto, aunque no digan "skill" ni "Quarkus": "agregar un servicio de reportes", "necesito un microservicio nuevo para X", "un servicio igual a activity-service", "scaffold service". También para revisar si un módulo Quarkus existente quedó bien cableado.
---

# Nuevo microservicio Quarkus

## Por qué existe

Un módulo nuevo en este reactor no es solo su carpeta: activity-service (E16) tocó **33 archivos fuera de su
módulo** solo en el esqueleto, y la v1 de este skill listaba 9. Lo que se olvida no falla al compilar el módulo, falla
después: un `<module>` sin `COPY` en los Dockerfiles rompe la imagen de **todos** los servicios; un módulo fuera de
Dependabot nunca avisa de un CVE; una DLT sin crear detiene el consumo. Por eso el cableado lo verifica un script, no
la memoria de nadie.

Los módulos existentes son la fuente de verdad. No inventes un patrón: copia el de la plantilla y adapta.

## Paso 1. Preguntar solo lo que cambia el resultado

1. **Nombre** → `artifactId`, paquete `com.alejandro.bank.<nombre>`, base y rol de Postgres.
2. **¿Expone API por el gateway**, o es solo consumidor/productor de Kafka?
3. **¿Tiene base propia?** (Flyway al arrancar.)
4. **¿Se mide en nativo?** Si el usuario duda: "¿corre en el stack normal o solo lo levantas aparte para medir?". Lo
   primero es JVM.

Lo demás (versión de Quarkus, puerto libre, convenciones) se lee del repo; no lo preguntes. Propón el puerto según
el mapa de `references/templates.md` y confírmalo con `lsof`.

## Paso 2. Elegir la plantilla

Lee `references/templates.md`: la tabla de las tres plantillas, lo que tienen en común y las trampas de cada una.
**activity-service es la opción por defecto** para un servicio nuevo con base, Kafka o REST: es la más reciente, ya
cableada completa y verificada contra el entorno real. Si la combinación pedida no coincide con ninguna plantilla,
dilo como decisión de diseño nueva antes de armarla.

## Paso 3. El módulo

Lee completos los archivos de la plantilla (pom, `application.properties`, `config-repo/<plantilla>.yml`,
Dockerfile, test resource, `Tokens`, `HealthTest`) y adáptalos. Empieza por un esqueleto que arranque: health, la
seguridad cerrada por defecto, la base migrada, y un `HealthTest` que lo pruebe. La lógica de negocio va después, en
tickets propios.

Crea los archivos de a uno y explica cada uno (qué es y por qué así): el usuario los revisa a medida que se crean.

## Paso 4. Cablearlo en el repo

Sigue `references/wiring.md` tabla por tabla: "Siempre" y las secciones que apliquen (base, Kafka, imagen JVM,
nativa, gateway). En cada archivo copia el bloque de activity-service y su comentario, adaptado al nuevo, con el
número de ticket.

Después corre, desde la raíz:

```bash
python3 .claude/skills/new-quarkus-service/scripts/check-wiring.py <svc>            # sin ruta pública
python3 .claude/skills/new-quarkus-service/scripts/check-wiring.py <svc> --gateway  # con ruta en el gateway
```

Deduce del módulo qué aplica (base, DLTs, imagen JVM o nativa) y lista cada lugar con ✓, ✗ o ! (aviso: hueco conocido
del repo con su ticket). No sigas con un ✗. Con `activity-service --gateway` da 39 ok y 0 faltan: si con el módulo
nuevo da menos lugares de los que esperas, compara con esa salida.

## Paso 5. Verificar ejecutando

Nada se da por listo por haberse generado. En este orden:

1. `./mvnw -pl <svc> -am test`, con el entorno local levantado (así se prueba que `test-port=0` funciona). Luego
   `<svc>/target/site/jacoco/jacoco.xml` existe y `<svc>/build/` no.
2. **Una prueba al revés** de cada regla importante: rómpela a propósito (quitar el `ON CONFLICT`, dejar pasar el 403,
   no crear la DLT), confirma que una prueba falla y restáurala. Si no falla ninguna, la prueba no prueba nada.
3. **Arranque real** contra el entorno local (`infra/start-local.sh`):
   `./mvnw -f <svc>/pom.xml io.quarkus:quarkus-maven-plugin:3.40.1:dev`, o
   `java -jar <svc>/target/quarkus-app/quarkus-run.jar` después de `package`. El health en verde, un token real de
   Keycloak (usuarios de prueba del realm local: `ana`, `asesor`) y el camino feliz con `curl`. Si necesita una base o
   un topic nuevo en un entorno que ya existe, mira `references/wiring.md`: **avisa antes de cualquier cosa que borre
   datos locales**.
4. **Imagen**: `docker build -f <svc>/Dockerfile -t bank-<svc>:local .` y `infra/scan-images.sh` (o Trivy sobre esa
   imagen). CRITICAL/HIGH con arreglo bloquean: se fijan en el pom antes del import de `quarkus-bom`. Nativo: avisa
   de los ~8 min antes de construir.
5. Si tiene ruta: las pruebas del gateway (`./mvnw -pl api-gateway -am test`) y la feature de Karate contra el
   entorno local (`cd tests/e2e && ./mvnw test -Dkarate.options="classpath:bank/<feature>.feature"`, reiniciando el
   gateway para que lea la ruta nueva).

## Paso 6. Reportar

Cierra con dos listas:

- **Armado y verificado**: cada archivo tocado y el comando que lo confirmó (incluida la salida final de
  `check-wiring.py`, las pruebas y la prueba al revés).
- **Pendiente de decisión humana**: el dominio (entidades, reglas, eventos, endpoints), y los avisos del script.

No hagas commit, push, PR ni merge por tu cuenta: en este repo cada uno se pide y se confirma aparte.
