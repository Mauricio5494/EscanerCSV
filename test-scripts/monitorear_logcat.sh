#!/bin/bash
# =============================================================================
# Monitoreo de logcat para EscanerCSV
# =============================================================================
# Filtra logs relevantes del paquete com.MGP.escanercsv
# =============================================================================

DEVICE_ID="cf68f6a0"
PACKAGE_NAME="com.MGP.escanercsv"
LOG_DIR="/home/sparky/Documentos/GitHub/EscanerCSV/test-logs"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)
LOG_FILE="$LOG_DIR/logcat_$TIMESTAMP.txt"

echo "Iniciando monitoreo de logcat..."
echo "Dispositivo: $DEVICE_ID"
echo "Paquete: $PACKAGE_NAME"
echo "Archivo de log: $LOG_FILE"
echo ""
echo "Presiona Ctrl+C para detener"
echo "=============================================="

# Guardar log completo y mostrar filtrado en pantalla
adb -s "$DEVICE_ID" logcat -v time | tee "$LOG_FILE" | grep --line-buffer -E \
    "EscanerCSV|PdfTableExtractor|GalleryFragment|ExportManager|TableDetector|PDF|XLSX|xlsx|ERROR|Fatal|Exception|Crash"
