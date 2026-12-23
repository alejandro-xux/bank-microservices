#!/usr/bin/env bash
# Revisa que la versión de Maven de las imágenes sea la del wrapper (BANK-134). Las imágenes no usan ./mvnw: instalan
# Maven en una capa propia con ADD --checksum, para que la CI no lo baje en cada build. Si alguien sube el wrapper y no
# los Dockerfiles (o al revés), la imagen compila con otro Maven que el de los desarrolladores y la CI: esto lo frena.
#   infra/check-maven-version.sh
set -euo pipefail
cd "$(dirname "$0")/.."

wrapper=$(sed -nE 's#^distributionUrl=.*/apache-maven-([0-9.]+)-bin\.zip$#\1#p' .mvn/wrapper/maven-wrapper.properties)
if [ -z "$wrapper" ]; then
  echo "✗ no encontré la versión en .mvn/wrapper/maven-wrapper.properties" >&2
  exit 1
fi

fail=0
for f in */Dockerfile*; do
  grep -q "apache-maven/" "$f" || continue
  for v in $(grep -oE 'apache-maven-[0-9.]+-bin\.tar\.gz|apache-maven-[0-9.]+/bin/mvn' "$f" | grep -oE '[0-9]+\.[0-9]+\.[0-9]+' | sort -u); do
    if [ "$v" != "$wrapper" ]; then
      echo "✗ $f usa Maven $v y el wrapper $wrapper" >&2
      fail=1
    fi
  done
done
[ "$fail" -eq 0 ] && echo "✓ las imágenes usan Maven $wrapper, como el wrapper"
exit "$fail"
