# Cambios por versión

## v0.0.4b-Experimental

- Exportación de PDF a XLSX con detección de tablas por coordenadas X/Y (sin plantilla objetivo).
- Detección automática de múltiples tablas por página y generación de una hoja por tabla.
- Filtro de ruido de gráficos (ejes y leyendas no se confunden con tablas).
- Acumulación de tablas de varias páginas para exportarlas en un mismo XLSX.
- Cache de documentos PDF abiertos: el procesamiento es notablemente más rápido al navegar entre páginas y al exportar.
- Diálogo para asignar nombre al archivo XLSX antes de guardar; si el nombre ya existe, se avisa sin cerrar el formulario.
- Orden de filas corregido: el encabezado va primero y los datos siguen de arriba hacia abajo.
- Filas vacías eliminadas al final de las tablas.
- pdfbox-android v2.0.27.0 vendored directamente en la app (sustituye a PDFBox 2.0.31 que usa java.awt.Point, inexistente en Android).

### Issues conocidos (v0.0.4b-Experimental)

- **Columnas invertidas en XLSX desde PDF**: al exportar tablas de PDF a XLSX, las columnas pueden aparecer en orden inverso o los datos de una fila caer en columnas incorrectas. Pendiente de corrección por el auditor de código (ver PdfTableUtils.kt y ExportManager.kt).
- **Segunda tabla de datos_prueba.pdf (página 2)**: la tabla "Detalle de operaciones" (OP-0001 a OP-0020) debe aparecer como hoja separada al procesar la página 2, pero aún requiere verificación end-to-end en dispositivo.
- **Ruido de gráfico en hoja 2**: el filtro de ruido de gráficos (Intento 13) debería descartar ejes y leyendas, pero requiere validación visual en LibreOffice contra datos_prueba.pdf página 1.

## v0.0.3b-3

- OCR con Google ML Kit y Tesseract (tess-two) sin conexión.
- Exportación a CSV, HTML y XLSX desde imágenes escaneadas.
- Pantalla de recorte de imagen con zoom, pan y guía de tercios.
- Historial de escaneos persistente.
- Pantalla de opciones: motor OCR, idioma de ML Kit, idioma de la app.
- Botón de donación PayPal.
- Modo sin conexión activado por defecto.
