package com.MGP.escanercsv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.google.mlkit.vision.text.Text
import com.MGP.escanercsv.tabla.estilo.EstiloTabla
import com.MGP.escanercsv.tabla.estilo.TablaEstiloDetector
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.text.Charsets
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellStyle
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.Font
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFWorkbook

/**
 * Lógica compartida de exportación entre CameraFragment y GalleryFragment.
 * Centraliza la generación de CSV, HTML y XLSX, el diálogo de formatos y el
 * compartir archivos vía FileProvider, para no duplicar código en ambos fragmentos.
 *
 * Cada exportación se registra automáticamente en el historial persistente
 * (HistorialManager) para que las conversiones antiguas queden disponibles.
 */
class ExportManager(
    private val contexto: Context,
    private val actividad: FragmentActivity,
    private val viewModel: EscanerCSVViewModel,
    private val onEstado: (String) -> Unit,
    private val onToast: (String, Int) -> Unit
) {

    private val historialManager = HistorialManager(contexto)

    /** Callback opcional: si se asigna, el CSV se guarda mediante "Guardar como..." en lugar de guardarse automáticamente. */
    var onGuardarCsvComo: ((contenido: String) -> Unit)? = null

    private fun nombreArchivoCsvConTimestamp(): String {
        val fecha = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return "escaner_$fecha.csv"
    }

    /**
     * Devuelve todos los archivos CSV del directorio de la app, ordenados del más
     * reciente al más antiguo.
     */
    fun listarArchivosCsv(): List<File> {
        val directorioCSV = File(
            contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
            "EscanerCSV"
        )
        if (!directorioCSV.exists()) {
            return emptyList()
        }
        return directorioCSV.listFiles()
            ?.filter { it.extension.equals("csv", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun exportarACsv(textoDetectado: String, ultimoResultadoOcr: Text?) {
        if (textoDetectado.isEmpty()) {
            onToast(contexto.getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT)
            return
        }
        onToast(contexto.getString(R.string.exportar_abriendo_dialogo), Toast.LENGTH_SHORT)
        preguntarFormatoYGuardar(textoDetectado, ultimoResultadoOcr) { formato, contenido ->
            when (formato) {
                "csv" -> {
                    if (onGuardarCsvComo != null) {
                        onGuardarCsvComo!!.invoke(contenido as String)
                    } else {
                        guardarCsv(contenido as String)
                    }
                }
                "html" -> guardarHtml(contenido as String)
                "xlsx" -> guardarXlsx(contenido as ByteArray)
            }
        }
    }

    fun compartirCSV(textoDetectado: String, ultimoResultadoOcr: Text?) {
        if (textoDetectado.isEmpty()) {
            onToast(contexto.getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT)
            return
        }
        onToast(contexto.getString(R.string.exportar_abriendo_dialogo), Toast.LENGTH_SHORT)
        preguntarFormatoYCompartir(textoDetectado, ultimoResultadoOcr) { formato, contenido ->
            when (formato) {
                "csv" -> compartirCsv(contenido as String)
                "html" -> compartirHtml(contenido as String)
                "xlsx" -> compartirXlsx(contenido as ByteArray)
            }
        }
    }

    private fun preguntarFormatoYGuardar(
        textoDetectado: String,
        ultimoResultadoOcr: Text?,
        accion: (formato: String, contenido: Any) -> Unit
    ) {
        val apps = obtenerAplicacionesCsv()
        val appsExcel = apps.filter { it.contains("Excel", ignoreCase = true) }
        val appsCsv = if (appsExcel.isNotEmpty()) appsExcel else apps.take(5)

        val opciones = arrayOf(
            contexto.getString(R.string.opcion_csv_coma),
            contexto.getString(R.string.opcion_csv_puntoycoma),
            contexto.getString(R.string.opcion_html),
            contexto.getString(R.string.opcion_xlsx)
        )

        val dialogo = androidx.appcompat.app.AlertDialog.Builder(contexto)
        dialogo.setTitle(R.string.dialogo_formato_titulo)
        dialogo.setItems(opciones) { _, cual ->
            when (cual) {
                0 -> {
                    val textoCsv = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildCsvFromText(it, ",")
                    } ?: textoDetectado
                    val textoNormalizado = textoCsv
                        .replace("\r\n", "\n")
                        .replace("\r", "\n")
                        .replace("\n", "\r\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_coma))
                }
                1 -> {
                    val textoCsv = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildCsvFromText(it, ";")
                    } ?: textoDetectado
                    val textoNormalizado = textoCsv
                        .replace("\r\n", "\n")
                        .replace("\r", "\n")
                        .replace("\n", "\r\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_puntoycoma))
                }
                2 -> {
                    val estilo = viewModel.estiloTabla.value
                    val estructura = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildTableStructure(it)
                    } ?: emptyList()
                    val html = generarHtmlTabla(estructura, estilo)
                    accion("html", html)
                    onEstado(contexto.getString(R.string.estado_html_generado))
                }
                3 -> {
                    val estilo = viewModel.estiloTabla.value
                    val estructura = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildTableStructureConCoordenadas(it)
                    } ?: emptyList()
                    val xlsx = generarXlsx(estructura, estilo)
                    accion("xlsx", xlsx)
                    onEstado(contexto.getString(R.string.estado_xlsx_generado))
                }
            }
        }
        dialogo.setNegativeButton(R.string.btn_cancelar) { _, _ -> }
        dialogo.show()
    }

    private fun preguntarFormatoYCompartir(
        textoDetectado: String,
        ultimoResultadoOcr: Text?,
        accion: (formato: String, contenido: Any) -> Unit
    ) {
        val apps = obtenerAplicacionesCsv()
        val appsExcel = apps.filter { it.contains("Excel", ignoreCase = true) }
        val appsCsv = if (appsExcel.isNotEmpty()) appsExcel else apps.take(5)

        val opciones = arrayOf(
            contexto.getString(R.string.opcion_csv_coma),
            contexto.getString(R.string.opcion_csv_puntoycoma),
            contexto.getString(R.string.opcion_html),
            contexto.getString(R.string.opcion_xlsx)
        )

        val dialogo = androidx.appcompat.app.AlertDialog.Builder(contexto)
        dialogo.setTitle(R.string.dialogo_formato_titulo)
        dialogo.setItems(opciones) { _, cual ->
            when (cual) {
                0 -> {
                    val textoCsv = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildCsvFromText(it, ",")
                    } ?: textoDetectado
                    val textoNormalizado = textoCsv
                        .replace("\r\n", "\n")
                        .replace("\r", "\n")
                        .replace("\n", "\r\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_coma))
                }
                1 -> {
                    val textoCsv = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildCsvFromText(it, ";")
                    } ?: textoDetectado
                    val textoNormalizado = textoCsv
                        .replace("\r\n", "\n")
                        .replace("\r", "\n")
                        .replace("\n", "\r\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_puntoycoma))
                }
                2 -> {
                    val estilo = viewModel.estiloTabla.value
                    val estructura = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildTableStructure(it)
                    } ?: emptyList()
                    val html = generarHtmlTabla(estructura, estilo)
                    accion("html", html)
                    onEstado(contexto.getString(R.string.estado_html_generado))
                }
                3 -> {
                    val estilo = viewModel.estiloTabla.value
                    val estructura = ultimoResultadoOcr?.let {
                        CsvTableBuilder.buildTableStructureConCoordenadas(it)
                    } ?: emptyList()
                    val xlsx = generarXlsx(estructura, estilo)
                    accion("xlsx", xlsx)
                    onEstado(contexto.getString(R.string.estado_xlsx_generado))
                }
            }
        }
        dialogo.setNegativeButton(R.string.btn_cancelar) { _, _ -> }
        dialogo.show()
    }

    private fun obtenerAplicacionesCsv(): List<String> {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            type = "text/csv"
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val resolveInfo = contexto.packageManager.queryIntentActivities(intent, 0)
        return resolveInfo
            .mapNotNull { it.activityInfo?.applicationInfo?.loadLabel(contexto.packageManager)?.toString() }
            .distinct()
            .sorted()
    }

    private fun generarHtmlTabla(estructura: List<List<String>>, estilo: EstiloTabla?): String {
        val encColor = estilo?.colorEncabezado ?: 0xFF4CAF50.toInt()
        val parColor = estilo?.colorFilaPar ?: 0xFFFFFFFF.toInt()
        val imparColor = estilo?.colorFilaImpar ?: 0xFFF5F5F5.toInt()
        val grosor = estilo?.grosorLineaDivisoria?.coerceAtLeast(1f) ?: 1

        fun colorHex(c: Int): String {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return "%02X%02X%02X".format(r, g, b)
        }

        fun escapeHtml(s: String): String {
            return s
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
        }

        val sb = StringBuilder()
        sb.append("<!DOCTYPE html>\n<html>\n<head>\n<meta charset='UTF-8'>\n<style>\n")
        sb.append("table { border-collapse: collapse; width: 100%; font-family: Arial, sans-serif; }\n")
        sb.append("th, td { border: ${grosor}px solid #000000; padding: 8px; text-align: left; }\n")
        sb.append("th { background-color: #${colorHex(encColor)}; color: #FFFFFF; }\n")
        sb.append("</style>\n</head>\n<body>\n<table>\n")

        // Colores de fondo de cada columna detectados en la imagen (XLSX y HTML deben coincidir).
        val coloresColumna = estilo?.coloresPorColumna

        for ((i, row) in estructura.withIndex()) {
            if (i == 0) {
                sb.append("  <tr>")
                for (cell in row) sb.append("<th>${escapeHtml(cell)}</th>")
                sb.append("</tr>\n")
            } else {
                val colorFila = if (i % 2 == 1) parColor else imparColor
                sb.append("  <tr>")
                for ((j, cell) in row.withIndex()) {
                    val color = if (coloresColumna != null && j < coloresColumna.size) {
                        coloresColumna[j]
                    } else {
                        colorFila
                    }
                    sb.append("<td style='background-color: #${colorHex(color)}'>${escapeHtml(cell)}</td>")
                }
                sb.append("</tr>\n")
            }
        }
        sb.append("</table>\n</body>\n</html>")
        return sb.toString()
    }

    private fun generarXlsx(estructura: List<List<CsvTableBuilder.CeldaExcel>>, estilo: EstiloTabla?): ByteArray {
        // --- INTENTO 9: Apache POI con coordenadas de Excel ---
        // Genera XLSX usando Apache POI, posicionando cada celda en su coordenada de Excel
        // (letra de columna y número de fila detectadas) para lograr un 1:1 con la imagen.

        val encColor = estilo?.colorEncabezado ?: 0xFF4CAF50.toInt()
        val parColor = estilo?.colorFilaPar ?: 0xFFFFFFFF.toInt()
        val imparColor = estilo?.colorFilaImpar ?: 0xFFF5F5F5.toInt()

        fun colorToRgb(c: Int): ByteArray {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return byteArrayOf(r.toByte(), g.toByte(), b.toByte())
        }

        val workbook = XSSFWorkbook()
        val sheet = workbook.createSheet("Hoja1")

        val font = workbook.createFont()
        font.setFontName("Calibri")
        font.setFontHeight(220.toShort()) // 11 puntos en twips

        // Estilo del encabezado (primera fila con datos)
        val headerStyle = workbook.createCellStyle()
        headerStyle.setFont(font)
        headerStyle.setFillForegroundColor(XSSFColor(colorToRgb(encColor)))
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND)
        headerStyle.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setBorderTop(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setBorderLeft(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setBorderRight(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setAlignment(org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER)
        headerStyle.setVerticalAlignment(org.apache.poi.ss.usermodel.VerticalAlignment.CENTER)

        // Colores de fondo de cada columna detectados en la imagen.
        val coloresColumna = estilo?.coloresPorColumna
        val tieneColores = coloresColumna?.isNotEmpty() == true

        // Cache de estilos de celda por (color de fondo, alineación)
        val estilosCache = mutableMapOf<Pair<Int, org.apache.poi.ss.usermodel.HorizontalAlignment>, CellStyle>()
        fun estiloParaCelda(
            color: Int,
            alineacion: org.apache.poi.ss.usermodel.HorizontalAlignment
        ): CellStyle {
            val clave = color to alineacion
            return estilosCache.getOrPut(clave) {
                val s = workbook.createCellStyle()
                s.setFont(font)
                s.setFillForegroundColor(XSSFColor(colorToRgb(color)))
                s.setFillPattern(FillPatternType.SOLID_FOREGROUND)
                s.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN)
                s.setBorderTop(org.apache.poi.ss.usermodel.BorderStyle.THIN)
                s.setBorderLeft(org.apache.poi.ss.usermodel.BorderStyle.THIN)
                s.setBorderRight(org.apache.poi.ss.usermodel.BorderStyle.THIN)
                s.setVerticalAlignment(org.apache.poi.ss.usermodel.VerticalAlignment.CENTER)
                s.setAlignment(alineacion)
                s
            }
        }

        // 1. Encontrar dimensiones del XLSX basadas en coordenadas de Excel
        var maxColExcel = 0
        var maxFilaExcel = 0
        for (fila in estructura) {
            for (celda in fila) {
                if (celda.columnaExcel != null && celda.columnaExcel > maxColExcel) {
                    maxColExcel = celda.columnaExcel
                }
                if (celda.filaExcel != null && celda.filaExcel > maxFilaExcel) {
                    maxFilaExcel = celda.filaExcel
                }
            }
        }

        // Determinar si hay coordenadas de Excel válidas (al menos una celda con ambas coordenadas)
        val hayCoordenadas = estructura.flatMap { it }.any { it.columnaExcel != null && it.filaExcel != null }

        if (!hayCoordenadas || estructura.isEmpty()) {
            // Fallback: llenar fila por fila como antes
            for ((i, row) in estructura.withIndex()) {
                val poiRow = sheet.createRow(i)
                val filaTexto = row.map { it.texto }
                for ((j, cell) in filaTexto.withIndex()) {
                    val poiCell = poiRow.createCell(j)
                    poiCell.setCellValue(cell)
                    val color = when {
                        i == 0 -> encColor
                        tieneColores && j < coloresColumna!!.size -> coloresColumna[j]
                        i % 2 == 1 -> parColor
                        else -> imparColor
                    }
                    val alineacion = if (i > 0 && cell.matches(Regex("-?\\d+(\\.\\d+)?"))) {
                        org.apache.poi.ss.usermodel.HorizontalAlignment.RIGHT
                    } else {
                        org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER
                    }
                    val cellStyle = if (i == 0) headerStyle else estiloParaCelda(color, alineacion)
                    poiCell.setCellStyle(cellStyle)
                }
            }
            val maxCols = estructura.maxOfOrNull { it.size } ?: 0
            for (j in 0 until maxCols) {
                var maxLen = 0
                for (row in estructura) {
                    if (j < row.size) {
                        maxLen = maxOf(maxLen, row[j].texto.length)
                    }
                }
                val anchoConMargen = (maxLen.coerceAtLeast(8) * 256 * 1.2f).toInt()
                val ancho = anchoConMargen.coerceAtLeast(256 * 12).coerceAtMost(256 * 40)
                sheet.setColumnWidth(j, ancho)
            }
        } else {
            // Llenar cada celda en su coordenada de Excel (columnaExcel, filaExcel)
            // filaExcel es 1-indexed (número real de Excel), POI usa 0-indexed
            val primeraFilaExcel = estructura.flatMap { it }.filter { it.filaExcel != null }.minOfOrNull { it.filaExcel!! } ?: 1

            for (fila in estructura) {
                for (celda in fila) {
                    if (celda.columnaExcel == null || celda.filaExcel == null) continue

                    val filaPoi = celda.filaExcel!! - 1  // convertir a 0-indexed para POI
                    val colPoi = celda.columnaExcel!!

                    val poiRow = if (sheet.getRow(filaPoi) != null) sheet.getRow(filaPoi)!! else sheet.createRow(filaPoi)
                    val poiCell = poiRow.createCell(colPoi)
                    poiCell.setCellValue(celda.texto)

                    // Determinar estilo: la primera fila de Excel es encabezado
                    val esEncabezado = celda.filaExcel == primeraFilaExcel
                    val color = when {
                        esEncabezado -> encColor
                        tieneColores && celda.columnaExcel < coloresColumna!!.size -> coloresColumna[celda.columnaExcel]
                        celda.filaExcel % 2 == 0 -> parColor
                        else -> imparColor
                    }
                    val alineacion = if (!esEncabezado && celda.texto.matches(Regex("-?\\d+(\\.\\d+)?"))) {
                        org.apache.poi.ss.usermodel.HorizontalAlignment.RIGHT
                    } else {
                        org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER
                    }
                    val cellStyle = if (esEncabezado) headerStyle else estiloParaCelda(color, alineacion)
                    poiCell.setCellStyle(cellStyle)
                }
            }

            // 3. Establecer ancho de columnas basado en el texto más largo de cada columna de Excel
            for (j in 0..maxColExcel) {
                var maxLen = 0
                for (fila in estructura) {
                    for (celda in fila) {
                        if (celda.columnaExcel == j) {
                            maxLen = maxOf(maxLen, celda.texto.length)
                        }
                    }
                }
                val anchoConMargen = (maxLen.coerceAtLeast(8) * 256 * 1.2f).toInt()
                val ancho = anchoConMargen.coerceAtLeast(256 * 12).coerceAtMost(256 * 40)
                sheet.setColumnWidth(j, ancho)
            }
        }

        val baos = ByteArrayOutputStream()
        workbook.write(baos)
        workbook.close()
        return baos.toByteArray()
    }

    private fun letraColumna(n: Int): String {
        val sb = StringBuilder()
        var n2 = n
        while (n2 > 0) {
            n2--
            sb.insert(0, (('A'.code + (n2 % 26)).toChar()))
            n2 /= 26
        }
        return sb.toString()
    }

    private fun guardarCsv(textoNormalizado: String) {
        try {
            val directorioCSV = File(
                contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "EscanerCSV"
            )
            if (!directorioCSV.exists()) {
                directorioCSV.mkdirs()
            }

            val archivoCSV = File(directorioCSV, nombreArchivoCsvConTimestamp())

            if (archivoCSV.exists()) {
                archivoCSV.delete()
            }

            val salida = FileOutputStream(archivoCSV)
            salida.write("﻿".toByteArray(Charsets.UTF_8))
            val escritor = OutputStreamWriter(salida, Charsets.UTF_8)
            escritor.write(textoNormalizado)
            if (!textoNormalizado.endsWith("\r\n")) {
                escritor.write("\r\n")
            }
            escritor.flush()
            escritor.close()
            salida.close()

            onEstado(contexto.getString(R.string.exportado_csv, archivoCSV.absolutePath))
            val preview = textoNormalizado.take(80).replace("\n", "\\n").replace("\r", "\\r")
            onToast(contexto.getString(R.string.datos_guardados_csv, archivoCSV.absolutePath, preview), Toast.LENGTH_LONG)

            viewModel.setEstado(textoNormalizado, Uri.fromFile(archivoCSV), archivoCSV.name)

            // Registrar en el historial permanente
            historialManager.registrarConversion(
                formato = "csv",
                nombreArchivo = archivoCSV.name,
                archivo = archivoCSV,
                textoPreview = textoNormalizado,
                uriImagen = viewModel.uriImagen.value?.toString()
            )
        } catch (e: IOException) {
            onEstado(contexto.getString(R.string.error_escribir_csv, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_escribir_csv, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun guardarHtml(textoHtml: String) {
        try {
            val directorio = File(
                contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "EscanerCSV"
            )
            if (!directorio.exists()) {
                directorio.mkdirs()
            }

            val archivo = File(directorio, "escaner_resultados.html")

            if (archivo.exists()) {
                archivo.delete()
            }

            val salida = FileOutputStream(archivo)
            salida.write(textoHtml.toByteArray(Charsets.UTF_8))
            salida.flush()
            salida.close()

            onEstado(contexto.getString(R.string.exportado_html, archivo.absolutePath))
            val preview = textoHtml.take(80).replace("\n", "\\n")
            onToast(contexto.getString(R.string.datos_guardados_html, archivo.absolutePath, preview), Toast.LENGTH_LONG)

            viewModel.setEstado(textoHtml, Uri.fromFile(archivo), archivo.name)

            // Registrar en el historial permanente
            historialManager.registrarConversion(
                formato = "html",
                nombreArchivo = archivo.name,
                archivo = archivo,
                textoPreview = textoHtml,
                uriImagen = viewModel.uriImagen.value?.toString()
            )
        } catch (e: IOException) {
            onEstado(contexto.getString(R.string.error_escribir_html, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_escribir_html, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun guardarXlsx(bytes: ByteArray) {
        try {
            val directorio = File(
                contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "EscanerCSV"
            )
            if (!directorio.exists()) {
                directorio.mkdirs()
            }

            val archivo = File(directorio, "escaner_resultados.xlsx")

            if (archivo.exists()) {
                archivo.delete()
            }

            val salida = FileOutputStream(archivo)
            salida.write(bytes)
            salida.flush()
            salida.close()

            onEstado(contexto.getString(R.string.exportado_xlsx, archivo.absolutePath))
            onToast(contexto.getString(R.string.datos_guardados_xlsx, archivo.absolutePath), Toast.LENGTH_LONG)

            viewModel.setEstado(archivo.name, Uri.fromFile(archivo), archivo.name)

            // Registrar en el historial permanente
            historialManager.registrarConversion(
                formato = "xlsx",
                nombreArchivo = archivo.name,
                archivo = archivo,
                textoPreview = "XLSX generado (${bytes.size} bytes)",
                uriImagen = viewModel.uriImagen.value?.toString()
            )
        } catch (e: IOException) {
            onEstado(contexto.getString(R.string.error_escribir_xlsx, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_escribir_xlsx, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun compartirCsv(textoNormalizado: String) {
        try {
            val directorioCSV = File(
                contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "EscanerCSV"
            )
            if (!directorioCSV.exists()) {
                directorioCSV.mkdirs()
            }

            val archivoCSV = File(directorioCSV, nombreArchivoCsvConTimestamp())

            if (archivoCSV.exists()) {
                archivoCSV.delete()
            }

            val salida = FileOutputStream(archivoCSV)
            salida.write("﻿".toByteArray(Charsets.UTF_8))
            val escritor = OutputStreamWriter(salida, Charsets.UTF_8)
            escritor.write(textoNormalizado)
            if (!textoNormalizado.endsWith("\r\n")) {
                escritor.write("\r\n")
            }
            escritor.flush()
            escritor.close()
            salida.close()

            val uriCSV = FileProvider.getUriForFile(
                contexto,
                "com.MGP.escanercsv.fileprovider",
                archivoCSV
            )

            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uriCSV, "text/csv")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

            val intentChooser = Intent.createChooser(intent, contexto.getString(R.string.compartir_csv_con))
            actividad.startActivity(intentChooser)

            onEstado(contexto.getString(R.string.csv_listo_abrir, archivoCSV.name))
            onToast(contexto.getString(R.string.csv_generado_listo), Toast.LENGTH_LONG)
        } catch (e: Exception) {
            onEstado(contexto.getString(R.string.error_compartir_csv, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_compartir_csv, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun compartirHtml(textoHtml: String) {
        try {
            val directorio = File(
                contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "EscanerCSV"
            )
            if (!directorio.exists()) {
                directorio.mkdirs()
            }

            val archivo = File(directorio, "escaner_resultados.html")

            if (archivo.exists()) {
                archivo.delete()
            }

            val salida = FileOutputStream(archivo)
            salida.write(textoHtml.toByteArray(Charsets.UTF_8))
            salida.flush()
            salida.close()

            val uriHtml = FileProvider.getUriForFile(
                contexto,
                "com.MGP.escanercsv.fileprovider",
                archivo
            )

            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uriHtml, "text/html")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

            val intentChooser = Intent.createChooser(intent, contexto.getString(R.string.compartir_html_con))
            actividad.startActivity(intentChooser)

            onEstado(contexto.getString(R.string.html_listo_abrir, archivo.name))
            onToast(contexto.getString(R.string.html_generado_listo), Toast.LENGTH_LONG)
        } catch (e: Exception) {
            onEstado(contexto.getString(R.string.error_compartir_html, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_compartir_html, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun compartirXlsx(bytes: ByteArray) {
        try {
            val directorio = File(
                contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "EscanerCSV"
            )
            if (!directorio.exists()) {
                directorio.mkdirs()
            }

            val archivo = File(directorio, "escaner_resultados.xlsx")

            if (archivo.exists()) {
                archivo.delete()
            }

            val salida = FileOutputStream(archivo)
            salida.write(bytes)
            salida.flush()
            salida.close()

            val uriXlsx = FileProvider.getUriForFile(
                contexto,
                "com.MGP.escanercsv.fileprovider",
                archivo
            )

            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uriXlsx, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

            val intentChooser = Intent.createChooser(intent, contexto.getString(R.string.compartir_xlsx_con))
            actividad.startActivity(intentChooser)

            onEstado(contexto.getString(R.string.xlsx_listo_abrir, archivo.name))
            onToast(contexto.getString(R.string.xlsx_generado_listo), Toast.LENGTH_LONG)
        } catch (e: Exception) {
            onEstado(contexto.getString(R.string.error_compartir_xlsx, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_compartir_xlsx, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }
}
