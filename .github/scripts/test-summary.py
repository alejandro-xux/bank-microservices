"""Resumen de las pruebas de un módulo para el PR (BANK-83), leído de los XML de JUnit.

Regla de CONTRIBUTING: el resultado se lee en los XML (cuántas pruebas, cuáles fallaron y con qué mensaje), no en
"BUILD SUCCESSFUL". Uso: python3 test-summary.py <módulo> [tarea]  (desde la raíz del repo; escribe Markdown a stdout).
Sin tarea (ci.yml, ya en Maven): los XML de Surefire en target/surefire-reports. Con tarea (native.yml, todavía en
Gradle: testNative para las pruebas contra el binario, BANK-107): los XML de Gradle en build/test-results/<tarea>
"""
import glob
import sys
import xml.etree.ElementTree as ET

module = sys.argv[1]
task = sys.argv[2] if len(sys.argv) > 2 else None
if task:
    reports = glob.glob(f"{module}/build/test-results/{task}/*.xml")
else:
    task = "test"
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
print(f"### {icon} {module}" + ("" if task == "test" else f" ({task})"))
if not reports:
    # Sin XML: no compiló o no llegó a correr ninguna prueba. No es un "verde"
    print("No hay resultados de pruebas (¿falló la compilación?). Ver el log del paso Pruebas.")
else:
    print(f"{tests} pruebas · {failed} fallos · {skipped} omitidas · {seconds:.0f} s de pruebas")
    for clazz, name, message in failures:
        print(f"- **{clazz}.{name}**: `{message}`")
