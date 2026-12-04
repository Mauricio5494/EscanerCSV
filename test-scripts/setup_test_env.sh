#!/bin/bash
# =============================================================================
# Entorno de pruebas para EscanerCSV
# =============================================================================
# Scripts para probar:
# - Instalación de APK
# - Monitoreo de logcat
# - Extracción de tablas PDF
# - Exportación XLSX
# =============================================================================

set -e

PROJECT_DIR="/home/sparky/Documentos/GitHub/EscanerCSV"
APK_PATH="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
DEVICE_ID="cf68f6a0"
PACKAGE_NAME="com.MGP.escanercsv"
LOG_DIR="$PROJECT_DIR/test-logs"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)

mkdir -p "$LOG_DIR"

echo "=============================================="
echo "Entorno de pruebas EscanerCSV"
echo "Fecha: $(date)"
echo "Dispositivo: $DEVICE_ID"
echo "=============================================="

# Verificar dispositivo conectado
echo ""
echo "[1/6] Verificando dispositivo ADB..."
if ! adb devices | grep -q "$DEVICE_ID"; then
    echo "ERROR: Dispositivo $DEVICE_ID no encontrado"
    adb devices
    exit 1
fi
echo "OK: Dispositivo $DEVICE_ID conectado"

# Verificar APK
echo ""
echo "[2/6] Verificando APK..."
if [ ! -f "$APK_PATH" ]; then
    echo "ERROR: APK no encontrado en $APK_PATH"
    exit 1
fi
echo "OK: APK encontrado ($(du -h "$APK_PATH" | cut -f1))"

# Instalar APK
echo ""
echo "[3/6] Instalando APK..."
adb -s "$DEVICE_ID" install -r "$APK_PATH"
echo "OK: APK instalado"

# Limpiar logs previos
echo ""
echo "[4/6] Limpiando logs previos..."
adb -s "$DEVICE_ID" logcat -c
echo "OK: Logcat limpiado"

echo ""
echo "=============================================="
echo "Entorno listo. Comandos disponibles:"
echo "  ./monitorear_logcat.sh    - Ver logs en tiempo real"
echo "  ./lanzar_app.sh           - Lanzar la app"
echo "  ./probar_pdf.sh <archivo> - Probar extracción de tabla PDF"
echo "  ./probar_xlsx.sh          - Probar exportación XLSX"
echo "=============================================="
