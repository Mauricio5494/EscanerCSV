#!/usr/bin/env bash
# Ejecuta los tests unitarios de la lógica PDF→XLSX y verifica el build.
set -euo pipefail

cd "$(dirname "$0")/.."

echo "=== Ejecutando tests unitarios (PdfTableUtils) ==="
./gradlew test --no-daemon

echo ""
echo "=== Verificando build debug ==="
./gradlew assembleDebug --no-daemon

echo ""
echo "=== Todo OK ==="
