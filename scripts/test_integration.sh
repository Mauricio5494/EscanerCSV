#!/usr/bin/env bash
# Prueba de integración PDF -> XLSX con el PDF real usando PDFBox + Apache POI (offline).
# No requiere dispositivo Android: compila y ejecuta un programa Java standalone.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR/.."

PDF="$HOME/Descargas/CCAA 2 - tabla auxiliar.pdf"
XLSX_OUT="/tmp/escaner_test_salida.xlsx"

if [ ! -f "$PDF" ]; then
    echo "ERROR: No se encontro el PDF en $PDF"
    exit 1
fi

GRADLE_CACHE="$HOME/.gradle/caches/modules-2/files-2.1"

# Buscar JARs necesarios en el cache de Gradle
find_jars() {
    local group="$1" artifact="$2" version="$3"
    find "$GRADLE_CACHE/$group/$artifact/$version/" -name "*.jar" 2>/dev/null | sort
}

CP=""
for jar in \
    $(find_jars org.apache.pdfbox pdfbox 2.0.31) \
    $(find_jars org.apache.pdfbox fontbox 2.0.31) \
    $(find_jars org.apache.pdfbox jempbox 1.8.17) \
    $(find_jars org.apache.poi poi 5.2.3) \
    $(find_jars org.apache.poi poi-ooxml 5.2.3) \
    $(find_jars org.apache.poi poi-ooxml-lite 5.2.3)
do
    CP="$CP:$jar"
done

# Añadir dependencias transitivas comunes de POI si existen
for jar in $(find "$GRADLE_CACHE" -name "*.jar" 2>/dev/null | grep -Ei "(xmlbeans|ooxml-schemas|commons-collections|commons-compress|stax-api|dom4j|commons-logging|commons-io|log4j)"); do
    CP="$CP:$jar"
done

echo "Classpath construido con $(echo "$CP" | tr ':' '\n' | grep -c .) JARs"

echo "=== Compilando clases Java ==="
cd "$SCRIPT_DIR"
javac -cp "$CP:." TestPdfToXlsx.java
CLASES_DIR="$SCRIPT_DIR"

echo "=== Ejecutando prueba de integración con PDF real ==="
java -cp "$CP:$CLASES_DIR" TestPdfToXlsx "$PDF" "$XLSX_OUT"

echo ""
echo "=== Prueba de integración completada ==="
echo "Salida: $XLSX_OUT"
