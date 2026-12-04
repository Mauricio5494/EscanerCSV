#!/bin/bash
# =============================================================================
# Lanzar la app EscanerCSV
# =============================================================================

DEVICE_ID="cf68f6a0"
PACKAGE_NAME="com.MGP.escanercsv"
MAIN_ACTIVITY="com.MGP.escanercsv.MainActivity"

echo "Lanzando app EscanerCSV..."
adb -s "$DEVICE_ID" shell am start -n "$PACKAGE_NAME/$MAIN_ACTIVITY"
echo "OK: App lanzada"
