#!/usr/bin/env python3
"""Revisa que un módulo Quarkus esté cableado en todo el repo (BANK-129).

Uso, desde la raíz del repo:
    python3 .claude/skills/new-quarkus-service/scripts/check-wiring.py <servicio> [--gateway]

La lista sale del diff real de E16 (BANK-124..128): cada lugar fuera del módulo que hubo que tocar para que
activity-service compile, se pruebe, se escanee, corra en el entorno local y en la E2E. Lo que aplica se deduce del
propio módulo (application.properties, Dockerfile); --gateway agrega las revisiones de la ruta pública.

Sale con 1 si falta algo obligatorio. Los "aviso" no fallan: son huecos conocidos del repo con su ticket.
"""
import pathlib
import re
import sys

ROOT = pathlib.Path.cwd()
results = []  # (estado, lugar, detalle)


def read(path):
    p = ROOT / path
    return p.read_text(encoding="utf-8") if p.exists() else None


def check(ok, place, detail, level="falta"):
    results.append(("ok" if ok else level, place, detail))


def section(text, start, end):
    """El texto entre la primera línea que contiene start y la siguiente que contiene end."""
    if text is None or start not in text:
        return ""
    after = text[text.index(start):]
    return after[: after.index(end)] if end in after else after


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if len(args) != 1:
        print(__doc__)
        sys.exit(2)
    svc = args[0]
    gateway = "--gateway" in sys.argv
    module = ROOT / svc
    if not (ROOT / "pom.xml").exists():
        sys.exit("Correlo desde la raíz del repo (donde está el pom.xml del reactor)")

    props = read(f"{svc}/src/main/resources/application.properties") or ""
    dockerfile = read(f"{svc}/Dockerfile") or ""
    port = re.search(r"^quarkus\.http\.port=(\d+)", props, re.M)
    port = port.group(1) if port else None
    native_only = "native-image" in dockerfile
    has_native = native_only or (module / "Dockerfile.native").exists()
    jvm_image = bool(dockerfile) and not native_only
    has_db = "quarkus.datasource.db-kind" in props
    dlts = sorted(set(re.findall(r"dead-letter-queue\.topic=(\S+)", props)))

    # --- El módulo en sí
    check(module.is_dir(), f"{svc}/", "el módulo existe")
    check(port is not None, f"{svc}/application.properties", "quarkus.http.port fijo (el mapa de puertos del README)")
    check("quarkus.http.test-port=0" in props, f"{svc}/application.properties",
          "quarkus.http.test-port=0: el 8081 es customers-service y las pruebas chocan con el entorno local")
    check("target/jacoco-report" in props and "/build/" not in props,
          f"{svc}/application.properties", "%test.quarkus.jacoco.report-location=target/jacoco-report (nunca build/)")
    check("/actuator/health" in props, f"{svc}/application.properties",
          "health en /actuator/health como los demás (HEALTHCHECK, scripts)")
    check(bool(dockerfile), f"{svc}/Dockerfile", "su imagen")

    # --- Reactor, build y calidad
    check(f"<module>{svc}</module>" in (read("pom.xml") or ""), "pom.xml", "<module> en el reactor")
    ci = read(".github/workflows/ci.yml") or ""
    check(f"- {svc}\n" in section(ci, "module:", "steps:"), "ci.yml (job test)", "matriz module:")
    sonar = read("sonar-project.properties") or ""
    modules_line = re.search(r"^sonar\.modules=(.*)$", sonar, re.M)
    check(modules_line is not None and svc in modules_line.group(1).split(","), "sonar-project.properties",
          "en sonar.modules")
    check(f"{svc}.sonar.coverage.jacoco.xmlReportPaths" in sonar, "sonar-project.properties",
          "su bloque (sources, tests, binaries, jacoco)")
    dependabot = read(".github/dependabot.yml") or ""
    check(f"- /{svc}\n" in section(dependabot, "package-ecosystem: maven", "package-ecosystem: github-actions"),
          "dependabot.yml (maven)", "directorio en el ecosystem maven")
    check(f"- /{svc}\n" in section(dependabot, "package-ecosystem: docker", "schedule:"),
          "dependabot.yml (docker)", "directorio en el ecosystem docker")
    jenkins = read("Jenkinsfile") or ""
    check(f"'{svc}'" in section(jenkins, "name 'MODULE'", "stages"), "Jenkinsfile", "matriz MODULE de Pruebas")
    unstash = re.search(r"\[([^\]]*)\]\.each \{ m -> unstash", jenkins)
    check(unstash is not None and f"'{svc}'" in unstash.group(1), "Jenkinsfile", "en la lista del unstash de Sonar")

    # --- El reactor dentro de las imágenes: cada Dockerfile copia todos los módulos
    check(f"!{svc}" in (read(".dockerignore") or ""), ".dockerignore", f"!{svc} (si no, el contexto no lo trae)")
    for df in sorted(ROOT.glob("*/Dockerfile*")):
        text = df.read_text(encoding="utf-8")
        if "COPY contracts contracts" in text:
            check(f"COPY {svc} {svc}" in text, str(df.relative_to(ROOT)), f"COPY {svc} {svc} (Maven lee el reactor entero)")

    # --- Configuración e infraestructura
    check((ROOT / f"config-repo/{svc}.yml").exists(), f"config-repo/{svc}.yml", "su configuración por entorno")
    if has_db:
        repo_yml = read(f"config-repo/{svc}.yml") or ""
        db = re.search(r"DB_NAME:([\w-]+)", repo_yml)
        db = db.group(1) if db else None
        init = read("infra/postgres/init.sql") or ""
        check(db is not None and f"CREATE DATABASE {db} " in init, "infra/postgres/init.sql",
              f"su base y su rol ({db or '¿DB_NAME?'})")
        if "quarkus.datasource.reactive=true" in props:
            check("reactive" in repo_yml and "url: postgresql://" in repo_yml, f"config-repo/{svc}.yml",
                  "la URL reactiva aparte de la JDBC (sin ella Quarkus desactiva el pool)")
    topics = read("infra/kafka/create-topics.sh") or ""
    for dlt in dlts:
        check(f"create {dlt} " in topics, "infra/kafka/create-topics.sh", f"su DLT {dlt}")

    # --- Imagen JVM: corre en el stack, se escanea y entra en la E2E
    compose = read("infra/docker-compose.yml") or ""
    if jvm_image:
        check(f"- {svc}\n" in section(ci, "service:", "env:"), "ci.yml (job images)", "matriz service: (hadolint + Trivy)")
        check(f"'{svc}'" in section(jenkins, "name 'SERVICE'", "stages"), "Jenkinsfile", "matriz SERVICE de Imágenes")
        e2e_loop = re.search(r"for service in ([^;]+); do", ci)
        check(e2e_loop is not None and svc in e2e_loop.group(1).split(), "ci.yml (job e2e)", "el loop for service in ...")
        check(svc in (read("infra/build-images.sh") or ""), "infra/build-images.sh", "SERVICES=(...)")
        check(f"bank-{svc}:local" in (read("infra/scan-images.sh") or ""), "infra/scan-images.sh", "la imagen a escanear")
        check(f"\n  {svc}:\n" in compose, "infra/docker-compose.yml", "el servicio (perfil app)")
        check(svc in (read("infra/stop-local.sh") or ""), "infra/stop-local.sh", "en el rm --stop de los contenedores")
        check(svc in (read("infra/start-local.sh") or ""), "infra/start-local.sh", "en el mensaje del modo --containers",
              level="aviso")
    if has_native:
        native = read(".github/workflows/native.yml") or ""
        check(f"- {svc}/**" in native, "native.yml", "paths: del pull_request y del push")
        check(svc in section(native, "service: [", "]"), "native.yml", "matriz service: [...]")
        if native_only:
            check(f"\n  {svc}:\n" in compose, "infra/docker-compose.yml", "el servicio (perfil native)")

    # --- La ruta pública
    if gateway:
        gw = read("config-repo/api-gateway.yml") or ""
        check(port is not None and f":{port}}}" in gw, "config-repo/api-gateway.yml",
              f"una ruta con uri ...:{port} (o lb:// si se registra en Eureka)")
        gw_compose = section(compose, "\n  api-gateway:\n", "\n  # ")
        check(f"http://{svc}:{port}" in gw_compose, "infra/docker-compose.yml (api-gateway)",
              f"la URI del servicio en el environment del gateway (http://{svc}:{port})")
        tests = " ".join(p.read_text(encoding="utf-8")
                         for p in (ROOT / "api-gateway/src/test").rglob("*RouteIntegrationTest.java"))
        check(port is not None and svc.split("-")[0] in tests.lower(), "api-gateway/src/test",
              "un *RouteIntegrationTest de su ruta")

    check(svc in (read("README.md") or ""), "README.md", "su sección (puerto, cómo correrlo, decisiones)")

    # --- Reporte
    width = max(len(r[1]) for r in results)
    for state, place, detail in results:
        mark = {"ok": "✓", "falta": "✗", "aviso": "!"}[state]
        print(f"{mark} {place.ljust(width)}  {detail}")
    missing = [r for r in results if r[0] == "falta"]
    warnings = [r for r in results if r[0] == "aviso"]
    kind = ("nativo" if native_only else "JVM" + (" + nativo" if has_native else "")) + (", con base" if has_db else "") \
        + (f", {len(dlts)} DLT" if dlts else "") + (", con ruta en el gateway" if gateway else "")
    print(f"\n{svc} ({kind}): {len(results) - len(missing) - len(warnings)} ok, {len(missing)} faltan, "
          f"{len(warnings)} avisos")
    sys.exit(1 if missing else 0)


if __name__ == "__main__":
    main()
