# PLAN.md — Loop de pulido PDF → XLSX 1:1 (algoritmo general, sin plantilla)

## Objetivo final
Generar un XLSX calco visual 1:1 de un PDF directamente desde la app Android, sin usar plantilla objetivo embebida ni APIs de terceros. El algoritmo debe funcionar con PDFBox (coordenadas X/Y) + Apache POI, detectando filas por Y, columnas por X y celdas merged de forma automática. Aplicar a:
- /home/sparky/Descargas/datos_prueba.pdf
- /home/sparky/Descargas/informe_complejo_prueba.pdf

Resultado satisfactorio: el XLSX refleja fielmente las tablas del PDF (mismas filas, columnas, valores y disposición visual) sin depender de una plantilla previa.

## Hallazgo clave (ya verificado)
Estos PDFs SÍ devuelven coordenadas Y distintas por página (21-35 valores distintos por página), a diferencia del PDF CCAA que tenía todas las Y iguales. Por tanto se puede agrupar en filas por Y y usar el algoritmo de coordenadas sin plantilla.

## Fases del loop

### Fase 1 — Análisis de coordenadas Y (HECHO)
- Verificar que PDFBox devuelve Y distintas en ambos PDFs. CONFIRMADO.
- Conclusión: no hace falta plantilla objetivo; el algoritmo de coordenadas es viable.

### Fase 2 — Mejorar aglutinación de palabras y detección de columnas (HECHO en script Java)
- PALABRA_GAP_X = 2f, COLUMN_GAG_GRUPO = 12f, umbrales adaptativos.
- Detectar columnas naturales por moda (umbral 15f), no forzar 28.
- Unir fragmentos de texto en palabras por gap X.

### Fase 3 — Detección de múltiples tablas por página (HECHO en script Java, v5)
- Heurística de firma de inicio: si todas las filas de un bloque empiezan con la misma X, es una tabla simple (v3).
- Si hay varianza en la X de inicio (tablas intercaladas sin gaps Y claros), usar extraerTablasPorFirmaX (firma X dominante iterativa).
- Generar una hoja de Excel por tabla detectada.

### Fase 4 — Generación XLSX general sin plantilla (HECHO: porteado a Kotlin)
- Número natural de columnas y filas (no forzado a 28 / 976).
- Celdas merged detectadas automáticamente (texto seguido de vacíos).
- Estilos: fuente Trebuchet MS, bordes finos, rellenos, anchos de columna, alturas de fila.
- Manejar texto suelto y gráficos sin forzar celdas vacías.
- ./gradlew test assembleDebug: BUILD SUCCESSFUL.
- Pendiente: verificar en dispositivo/emulador con ambos PDFs.

### Fase 5 — Prueba con datos_prueba.pdf (HECHO en script Java, HECHO en app build)
- P1: 14×8 ✓, P2: 21×9 ✓. Datos verificados contra pdftotext.
- Build de app: BUILD SUCCESSFUL. Fluido conectado: mostrarPaginaPdf -> procesarPaginaPdfConPdfBox -> extraerTablaDePaginaUri -> exportManager.estructuraPdf -> btnExportarXlsxPdf.

### Fase 6 — Prueba con informe_complejo_prueba.pdf (HECHO en script Java, HECHO en app build)
- P1: 5×5 ✓, P2: 3 tablas (departamento 6×4, indicadores 3×2, mensual 13×7) ✓.
- P3: 13×6 ✓, P4: 25×12 ✓, P5: 15×7 ✓, P6: 15×6 ✓, P7: 15×6 ✓, P8: 25×12 ✓.
- Build de app: BUILD SUCCESSFUL.

### Fase 7 — Verificación estructural final (HECHO)
- XLSX generados en /tmp/ para las 10 páginas de ambos PDFs.
- Contenido verificado con LeerXlsx.java: datos_prueba P2 da 21×9 con encabezado correcto y 20 transacciones OP-0001 a OP-0020, calco 1:1 del PDF.
- Pendiente: abrir en LibreOffice para confirmar que se lee correctamente (pendiente de entorno gráfico).

### Fase 8 — Auditoría de código y pulir (HECHO en código; pendiente verificación manual en dispositivo)
- Sub-agente de auditoría ejecutado: revisó PdfTableUtils.kt, PdfTableExtractor.kt, ExportManager.kt, TableDetector.kt y PdfPageRenderer.kt. Hallazgos críticos aplicados: `PDFBoxResourceLoader.init(contexto)` en `PdfTableExtractor.init` (sin esto, pdfbox-android falla en `PDFTextStripper.<clinit>` al no encontrar el recurso `BidiMirroring.txt` en Android). Otros hallazgos anotados en INTENTOS.md (temp files no borrados, OOM PDFs grandes, excepciones sin capturar en APIs públicas) quedan como mejoras posteriores.
- Vendoring de pdfbox-android v2.0.27.0 (INTENTOS.md, Intento 10): PDFBox 2.0.31 usa `java.awt.Point` (inexistente en Android); pdfbox-android v2.0.7.0 de JitPack tiene bug en `PDFTextStripper.<clinit>` (recurso ausente → NPE). Se vendoredon las 681 fuentes y 112 assets de v2.0.27.0 directamente en `app/src/main/java/com/tom_roush/pdfbox/` y `app/src/main/assets/com/tom_roush/pdfbox/resources/`. Se eliminó `JPXFilter` (requería `com.gemalto.jp2:jp2-android`, inexistente) y su registro en `FilterFactory`. Agregadas dependencias BouncyCastle a `app/build.gradle.kts`.
- `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL. APK instalado en cf68f6a0. App arranca sin crashes; logcat limpio de FATAL/ExceptionInInitializerError/NoClassDef/java.awt de nuestra app.
- Intento 12 (fix orden filas + filtro filas vacías): aplicado, build exitoso, instalado en cf68f6a0.
- Intento 13 (filtro ruido gráfico + acumulación multi-página): aplicado, build exitoso, instalado en cf68f6a0.
- Intento 14 (cache de PDDocument para evitar recargas repetidas): aplicado, build exitoso, instalado en cf68f6a0. Debería mejorar drásticamente la velocidad al navegar entre páginas y al exportar.
- Intento 15 (diálogo de nombre al guardar XLSX + verificación de existencia): aplicado, build exitoso, instalado en cf68f6a0. El usuario asigna el nombre antes de guardar; si el archivo ya existe se muestra aviso sin cerrar el formulario.
- Pendiente: verificación end-to-end en dispositivo con ambos PDFs (usuario abre cada PDF desde el selector → `procesarPaginaPdfConPdfBox` → exportar XLSX) y validar visualmente en LibreOffice. No se puede automatizar el toque al selector (`input tap` requiere INJECT_EVENTS, build de producción sin root; scoped storage bloquea `file://` directo). Requiere toque manual del usuario.

### Fase 9 — Verificación final en dispositivo y reporte (PENDIENTE)
- Usuario verifica en cf68f6a0:
  a) Rendimiento: procesamiento de PDF debe ser notablemente más rápido (cache de PDDocument evita recargar el documento en cada página).
  b) Diálogo de nombre: al exportar XLSX se abre el diálogo para asignar nombre; si el archivo existe, se muestra "El nombre del archivo está en uso, cambie el nombre" y el diálogo permanece abierto.
  c) datos_prueba.pdf página 1: XLSX hoja "Pagina 1" = tabla resumen mensual (Encabezado → Ene → ... → Dic → TOTAL), sin ruido del gráfico.
  d) datos_prueba.pdf página 2: XLSX hoja "Pagina 2" = tabla "Detalle de operaciones" (OP-0001 a OP-0020, 9 columnas).
  e) informe_complejo_prueba.pdf: todas las páginas generan hojas correctas.
- Validar visualmente en LibreOffice los XLSX generados contra ambos PDFs.
- Reportar cambios listos para commitear (usuario hace el commit).

## Reglas del loop
- Cada intento que no mejore la métrica se documenta en INTENTOS.md como fallido y se descarta.
- No se avanza a la siguiente fase hasta que la actual mejore métricamente o se demuestre inviable.
- Se usa sub-agente de documentación cuando falta información técnica.
- Se usa Auditor de código cuando hay más de 100 líneas nuevas o errores repetidos.
- NO PARAR hasta que el resultado sea satisfactorio para ambos PDFs.
