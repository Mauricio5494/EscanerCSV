#!/bin/bash
# =============================================================================
# Probar extracción de tabla PDF
# =============================================================================
# Empuja un PDF de prueba al dispositivo y verifica logs
# Uso: ./probar_pdf.sh <ruta_al_pdf>
# =============================================================================

DEVICE_ID="cf68f6a0"
PACKAGE_NAME="com.MGP.escanercsv"
PDF_PATH="$1"
REMOTE_PATH="/sdcard/Download/test_tabla.pdf"
LOG_DIR="/home/sparky/Documentos/GitHub/EscanerCSV/test-logs"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)

if [ -z "$PDF_PATH" ]; then
    echo "Uso: $0 <ruta_al_pdf>"
    echo "Ejemplo: $0 /home/sparky/Descargas/CCAA\ 2\ -\ tabla\ auxiliar.pdf"
    exit 1
fi

if [ ! -f "$PDF_PATH" ]; then
    echo "ERROR: Archivo no encontrado: $PDF_PATH"
    exit 1
fi

echo "=============================================="
echo "Prueba de extracción de tabla PDF"
echo "Archivo: $PDF_PATH"
echo "=============================================="

# Empujar PDF al dispositivo
echo ""
echo "[1/4] Enviando PDF al dispositivo..."
adb -s "$DEVICE_ID" push "$PDF_PATH" "$REMOTE_PATH"
echo "OK: PDF enviado a $REMOTE_PATH"

# Obtener URI del PDF (content://)
echo ""
echo "[2/4] Obteniendo URI del PDF..."
URI_OUTPUT=$(adb -s "$DEVICE_ID" shell content query --uri "content://media/external/file" --projection "_data" --where "_data='$REMOTE_PATH'" 2>/dev/null || echo "")
echo "URI obtenida: $URI_OUTPUT"

# Lanzar la app
echo ""
echo "[3/4] Lanzando app..."
adb -s "$DEVICE_ID" shell am start -n "$PACKAGE_NAME/com.MGP.escanercsv.MainActivity"
sleep 2

echo ""
echo "[4/4] Monitoreando logcat durante 15 segundos..."
echo "Presiona Ctrl+C para detener antes"
echo "=============================================="

# Capturar logs de la prueba
adb -s "$DEVICE_ID" logcat -v time | grep --line-buffer -E \
    "EscanerCSV|PdfTableExtractor|GalleryFragment|ExportManager|PDF|Tabla|XLSX|ERROR|Fatal|Exception|Crash|tabla extraída" \
    > "$LOG_DIR/pdf_test_$TIMESTAMP.txt" 2>&1 &
LOGPID=$!

sleep 15
kill $LOGPID 2>/dev/null || true

echo ""
echo "=============================================="
echo "Prueba completada. Log guardado en:"
echo "$LOG_DIR/pdf_test_$TIMESTAMP.txt"
echo "=============================================="

# Mostrar resumen de errores
echo ""
echo "Resumen de errores encontrados:"
grep -iE "ERROR|Fatal|Exception|Crash|fail" "$LOG_DIR/pdf_test_$TIMESTAMP.txt" || echo "No se encontraron errores críticos"
