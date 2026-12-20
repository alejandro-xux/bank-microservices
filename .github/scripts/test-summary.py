"""Resumen de las pruebas de un módulo para el PR (BANK-83), leído de los XML de JUnit.

Regla de CONTRIBUTING: el resultado se lee en los XML (cuántas pruebas, cuáles fallaron y con qué mensaje), no en
"BUILD SUCCESSFUL". Uso: python3 test-summary.py <módulo> [modo]  (desde la raíz del repo; escribe Markdown a stdout).
Sin modo (ci.yml): los XML de Surefire en target/surefire-reports. Con modo "native" (native.yml, BANK-107: las
pruebas @QuarkusIntegrationTest contra el binario, con maven-failsafe-plugin): los XML en target/failsafe-reports
"""
import glob
import sys
import xml.etree.ElementTree as ET

module = sys.argv[1]
mode = sys.argv[2] if len(sys.argv) > 2 else "test"
if mode == "native":
    # Solo los TEST-*.xml (uno por clase, formato testsuite): failsafe-summary.xml es su propio resumen con otro
    # formato (sin los atributos tests/skipped/time que se leen abajo)
    reports = glob.glob(f"{module}/target/failsafe-reports/TEST-*.xml")
else:
    reports = glob.glob(f"{module}/target/surefire-reports/*.xml")

tests = failed = skipped = 0
seconds = 0.0
failures = []
for path in reports:
    suite = ET.parse(path).getroot()
    tests += int(suite.get("tests"))
    skipped += int(suite.get("skipped"))
    seconds += float(suite.get("time"))
    for case in suite.iter("testcase"):
        problem = case.find("failure")
        if problem is None:
            problem = case.find("error")
        if problem is not None:
            failed += 1
            message = (problem.get("message") or "").strip().splitlines()
            failures.append((case.get("classname").split(".")[-1], case.get("name"), message[0][:200] if message else ""))

icon = "❌" if failed or not reports else "✅"
print(f"### {icon} {module}" + ("" if mode == "test" else f" ({mode})"))
if not reports:
    # Sin XML: no compiló o no llegó a correr ninguna prueba. No es un "verde"
    print("No hay resultados de pruebas (¿falló la compilación?). Ver el log del paso Pruebas.")
else:
    print(f"{tests} pruebas · {failed} fallos · {skipped} omitidas · {seconds:.0f} s de pruebas")
    for clazz, name, message in failures:
        print(f"- **{clazz}.{name}**: `{message}`")
