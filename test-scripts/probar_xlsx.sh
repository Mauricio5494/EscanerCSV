#!/bin/bash
# =============================================================================
# Probar exportación XLSX
# =============================================================================
# Verifica que la exportación XLSX funcione correctamente
# =============================================================================

DEVICE_ID="cf68f6a0"
PACKAGE_NAME="com.MGP.escanercsv"
LOG_DIR="/home/sparky/Documentos/GitHub/EscanerCSV/test-logs"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)

echo "=============================================="
echo "Prueba de exportación XLSX"
echo "=============================================="

echo ""
echo "[1/3] Lanzando app..."
adb -s "$DEVICE_ID" shell am start -n "$PACKAGE_NAME/com.MGP.escanercsv.MainActivity"
sleep 2

echo ""
echo "[2/3] Monitoreando logcat durante 20 segundos para eventos XLSX..."
echo "Presiona Ctrl+C para detener antes"
echo "=============================================="

adb -s "$DEVICE_ID" logcat -v time -c 2>/dev/null || true

adb -s "$DEVICE_ID" logcat -v time | grep --line-buffer -E \
    "EscanerCSV|ExportManager|XLSX|xlsx|exportado_xlsx|error_escribir_xlsx|ERROR|Fatal|Exception|Crash" \
    > "$LOG_DIR/xlsx_test_$TIMESTAMP.txt" 2>&1 &
LOGPID=$!

sleep 20
kill $LOGPID 2>/dev/null || true

echo ""
echo "[3/3] Verificando archivos XLSX generados en el dispositivo..."
FILES=$(adb -s "$DEVICE_ID" shell ls /data/data/$PACKAGE_NAME/files/EscanerCSV/*.xlsx 2>/dev/null || echo "No se encontraron archivos XLSX")
echo "$FILES"

echo ""
echo "=============================================="
echo "Prueba completada. Log guardado en:"
echo "$LOG_DIR/xlsx_test_$TIMESTAMP.txt"
echo "=============================================="

echo ""
echo "Resumen de eventos XLSX:"
grep -iE "XLSX|xlsx|exportado|error" "$LOG_DIR/xlsx_test_$TIMESTAMP.txt" || echo "No se encontraron eventos XLSX"

echo ""
echo "Errores críticos:"
grep -iE "ERROR|Fatal|Exception|Crash" "$LOG_DIR/xlsx_test_$TIMESTAMP.txt" || echo "No se encontraron errores críticos"
