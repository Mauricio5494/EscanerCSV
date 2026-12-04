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
import com.MGP.escanercsv.pdf.PdfTableExtractor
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
import kotlin.text.Charsets
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellStyle
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.Font
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import com.MGP.escanercsv.tabla.TableDetector
import com.MGP.escanercsv.tabla.TableDetector.CeldaExcel
import com.MGP.escanercsv.tabla.TableDetector.CoordenadasExcel
import com.MGP.escanercsv.tabla.TableDetector.TableStructure
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.VerticalAlignment
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.util.CellRangeAddress

class ExportManager(
    private val contexto: Context,
    private val actividad: FragmentActivity,
    private val viewModel: EscanerCSVViewModel,
    private val onEstado: (String) -> Unit,
    private val onToast: (String, Int) -> Unit
) {

    private val historialManager = HistorialManager(contexto)

    var onGuardarCsvComo: ((contenido: String) -> Unit)? = null

    /** Estructuras de tabla extraídas directamente de un PDF (por PdfTableExtractor).
     *  Clave: índice de página (0-based). Valor: lista de estructuras de tabla de esa página.
     *  Cuando no está vacía, la exportación a XLSX genera una hoja por estructura en lugar del OCR.
     *  Se acumulan las estructuras de todas las páginas procesadas para exportar varias tablas
     *  de varias páginas en un mismo XLSX. */
    var estructuraPdf: MutableMap<Int, List<TableStructure>> = mutableMapOf()

    /** Todas las estructuras de todas las páginas procesadas, combinadas en una sola lista. */
    val estructuraPdfCombinada: List<TableStructure>
        get() = estructuraPdf.values.flatten()

    /** URI del PDF de origen (para consultar coordenadas Y y texto plano como fallback). */
    var uriPdf: Uri? = null

    private val pdfExtractor by lazy { PdfTableExtractor.create(contexto) }

    private fun nombreArchivoCsvConTimestamp(): String {
        val fecha = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return "escaner_$fecha.csv"
    }

    fun listarArchivosCsv(): List<File> {
        val directorioCSV = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
        if (!directorioCSV.exists()) return emptyList()
        return directorioCSV.listFiles()
            ?.filter { it.extension.equals("csv", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun exportarACsv(textoDetectado: String, ultimoResultadoOcr: Text?) {
        if (textoDetectado.isEmpty()) {
            actividad.runOnUiThread { onToast(contexto.getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT) }
            return
        }
        actividad.runOnUiThread { onToast(contexto.getString(R.string.exportar_abriendo_dialogo), Toast.LENGTH_SHORT) }
        preguntarFormatoYGuardar(textoDetectado, ultimoResultadoOcr) { formato, contenido ->
            when (formato) {
                "csv" -> {
                    if (onGuardarCsvComo != null) onGuardarCsvComo!!.invoke(contenido as String)
                    else guardarCsv(contenido as String)
                }
                "html" -> guardarHtml(contenido as String)
                "xlsx" -> java.lang.Thread { guardarXlsx(contenido as ByteArray) }.start()
            }
        }
    }

    fun compartirCSV(textoDetectado: String, ultimoResultadoOcr: Text?) {
        if (textoDetectado.isEmpty()) {
            actividad.runOnUiThread { onToast(contexto.getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT) }
            return
        }
        actividad.runOnUiThread { onToast(contexto.getString(R.string.exportar_abriendo_dialogo), Toast.LENGTH_SHORT) }
        preguntarFormatoYCompartir(textoDetectado, ultimoResultadoOcr) { formato, contenido ->
            when (formato) {
                "csv" -> compartirCsv(contenido as String)
                "html" -> compartirHtml(contenido as String)
                "xlsx" -> java.lang.Thread { compartirXlsx(contenido as ByteArray) }.start()
            }
        }
    }

    private fun preguntarFormatoYGuardar(textoDetectado: String, ultimoResultadoOcr: Text?, accion: (String, Any) -> Unit) {
        val apps = obtenerAplicacionesCsv()
        val appsExcel = apps.filter { it.contains("Excel", ignoreCase = true) }
        val appsCsv = if (appsExcel.isNotEmpty()) appsExcel else apps.take(5)
        val opciones = arrayOf(contexto.getString(R.string.opcion_csv_coma), contexto.getString(R.string.opcion_csv_puntoycoma), contexto.getString(R.string.opcion_html), contexto.getString(R.string.opcion_xlsx))
        val dialogo = androidx.appcompat.app.AlertDialog.Builder(contexto)
        dialogo.setTitle(R.string.dialogo_formato_titulo)
        dialogo.setItems(opciones) { _, cual ->
            when (cual) {
                0 -> {
                    val textoCsv = ultimoResultadoOcr?.let { CsvTableBuilder.buildCsvFromText(it, ",") } ?: textoDetectado
                    val textoNormalizado = textoCsv.replace("\\r\\n", "\\n").replace("\\r", "\\n").replace("\\n", "\\r\\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_coma))
                }
                1 -> {
                    val textoCsv = ultimoResultadoOcr?.let { CsvTableBuilder.buildCsvFromText(it, ";") } ?: textoDetectado
                    val textoNormalizado = textoCsv.replace("\\r\\n", "\\n").replace("\\r", "\\n").replace("\\n", "\\r\\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_puntoycoma))
                }
                2 -> {
                    val estilo = viewModel.estiloTabla.value
                    val estructura = ultimoResultadoOcr?.let { CsvTableBuilder.buildTableStructure(it) } ?: emptyList()
                    val html = generarHtmlTabla(estructura, estilo)
                    accion("html", html)
                    onEstado(contexto.getString(R.string.estado_html_generado))
                }
                3 -> {
                    val estilo = viewModel.estiloTabla.value
                    // Si hay estructura de PDF extraída, usarla directamente para XLSX (no depende del OCR)
                    if (ultimoResultadoOcr == null && estructuraPdfCombinada.isNotEmpty()) {
                        val uriLocal = uriPdf
                        java.lang.Thread {
                            try {
                                val xlsx = if (uriLocal != null && pdfExtractor.coordenadasYImprecises(uriLocal)) {
                                    // Fallback: texto plano cuando las coordenadas Y son imprecisas
                                    val lineas = pdfExtractor.extraerTextoPlano(uriLocal)
                                    generarXlsxDesdeTextoPlano(lineas, "ccaa", estilo)
                                } else {
                                    generarXlsxDesdePdfMulti(estructuraPdfCombinada, "ccaa", estilo)
                                }
                                actividad.runOnUiThread {
                                    accion("xlsx", xlsx)
                                    onEstado(contexto.getString(R.string.estado_xlsx_generado))
                                }
                            } catch (e: Exception) {
                                actividad.runOnUiThread {
                                    onEstado("Error generando XLSX desde PDF: ${e.message ?: "desconocido"}")
                                    Toast.makeText(contexto, "Error XLSX: ${e.message ?: "desconocido"}", Toast.LENGTH_LONG).show()
                                }
                                android.util.Log.e("EscanerCSV", "Error generando XLSX desde PDF", e)
                            }
                        }.start()
                    } else {
                        val estructura = ultimoResultadoOcr?.let { CsvTableBuilder.buildTableStructureConCoordenadas(it) } ?: emptyList()
                        if (estructura.isEmpty()) {
                            actividad.runOnUiThread {
                                onToast(contexto.getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT)
                                onEstado(contexto.getString(R.string.exportar_no_texto))
                            }
                        } else {
                            java.lang.Thread {
                                try {
                                    val xlsx = generarXlsx(estructura, estilo)
                                    actividad.runOnUiThread {
                                        accion("xlsx", xlsx)
                                        onEstado(contexto.getString(R.string.estado_xlsx_generado))
                                    }
                                } catch (e: Exception) {
                                    actividad.runOnUiThread {
                                        onEstado("Error generando XLSX: ${e.message ?: "desconocido"}")
                                        Toast.makeText(contexto, "Error XLSX: ${e.message ?: "desconocido"}", Toast.LENGTH_LONG).show()
                                    }
                                    android.util.Log.e("EscanerCSV", "Error generando XLSX", e)
                                }
                            }.start()
                        }
                    }
                }
            }
        }
        dialogo.setNegativeButton(R.string.btn_cancelar) { _, _ -> }
        dialogo.show()
    }

    private fun preguntarFormatoYCompartir(textoDetectado: String, ultimoResultadoOcr: Text?, accion: (String, Any) -> Unit) {
        val apps = obtenerAplicacionesCsv()
        val appsExcel = apps.filter { it.contains("Excel", ignoreCase = true) }
        val appsCsv = if (appsExcel.isNotEmpty()) appsExcel else apps.take(5)
        val opciones = arrayOf(contexto.getString(R.string.opcion_csv_coma), contexto.getString(R.string.opcion_csv_puntoycoma), contexto.getString(R.string.opcion_html), contexto.getString(R.string.opcion_xlsx))
        val dialogo = androidx.appcompat.app.AlertDialog.Builder(contexto)
        dialogo.setTitle(R.string.dialogo_formato_titulo)
        dialogo.setItems(opciones) { _, cual ->
            when (cual) {
                0 -> {
                    val textoCsv = ultimoResultadoOcr?.let { CsvTableBuilder.buildCsvFromText(it, ",") } ?: textoDetectado
                    val textoNormalizado = textoCsv.replace("\\r\\n", "\\n").replace("\\r", "\\n").replace("\\n", "\\r\\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_coma))
                }
                1 -> {
                    val textoCsv = ultimoResultadoOcr?.let { CsvTableBuilder.buildCsvFromText(it, ";") } ?: textoDetectado
                    val textoNormalizado = textoCsv.replace("\\r\\n", "\\n").replace("\\r", "\\n").replace("\\n", "\\r\\n")
                    accion("csv", textoNormalizado)
                    onEstado(contexto.getString(R.string.estado_csv_puntoycoma))
                }
                2 -> {
                    val estilo = viewModel.estiloTabla.value
                    val estructura = ultimoResultadoOcr?.let { CsvTableBuilder.buildTableStructure(it) } ?: emptyList()
                    val html = generarHtmlTabla(estructura, estilo)
                    accion("html", html)
                    onEstado(contexto.getString(R.string.estado_html_generado))
                }
                3 -> {
                    val estilo = viewModel.estiloTabla.value
                    // Si hay estructura de PDF extraída, usarla directamente para XLSX (no depende del OCR)
                    if (ultimoResultadoOcr == null && estructuraPdfCombinada.isNotEmpty()) {
                        val uriLocal = uriPdf
                        java.lang.Thread {
                            try {
                                val xlsx = if (uriLocal != null && pdfExtractor.coordenadasYImprecises(uriLocal)) {
                                    // Fallback: texto plano cuando las coordenadas Y son imprecisas
                                    val lineas = pdfExtractor.extraerTextoPlano(uriLocal)
                                    generarXlsxDesdeTextoPlano(lineas, "ccaa", estilo)
                                } else {
                                    generarXlsxDesdePdfMulti(estructuraPdfCombinada, "ccaa", estilo)
                                }
                                actividad.runOnUiThread {
                                    accion("xlsx", xlsx)
                                    onEstado(contexto.getString(R.string.estado_xlsx_generado))
                                }
                            } catch (e: Exception) {
                                actividad.runOnUiThread {
                                    onEstado("Error generando XLSX desde PDF: ${e.message ?: "desconocido"}")
                                    Toast.makeText(contexto, "Error XLSX: ${e.message ?: "desconocido"}", Toast.LENGTH_LONG).show()
                                }
                                android.util.Log.e("EscanerCSV", "Error generando XLSX desde PDF", e)
                            }
                        }.start()
                    } else {
                        val estructura = ultimoResultadoOcr?.let { CsvTableBuilder.buildTableStructureConCoordenadas(it) } ?: emptyList()
                        if (estructura.isEmpty()) {
                            actividad.runOnUiThread {
                                onToast(contexto.getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT)
                                onEstado(contexto.getString(R.string.exportar_no_texto))
                            }
                        } else {
                            java.lang.Thread {
                                try {
                                    val xlsx = generarXlsx(estructura, estilo)
                                    actividad.runOnUiThread {
                                        accion("xlsx", xlsx)
                                        onEstado(contexto.getString(R.string.estado_xlsx_generado))
                                    }
                                } catch (e: Exception) {
                                    actividad.runOnUiThread {
                                        onEstado("Error generando XLSX: ${e.message ?: "desconocido"}")
                                        Toast.makeText(contexto, "Error XLSX: ${e.message ?: "desconocido"}", Toast.LENGTH_LONG).show()
                                    }
                                    android.util.Log.e("EscanerCSV", "Error generando XLSX", e)
                                }
                            }.start()
                        }
                    }
                }
            }
        }
        dialogo.setNegativeButton(R.string.btn_cancelar) { _, _ -> }
        dialogo.show()
    }

    private fun obtenerAplicacionesCsv(): List<String> {
        val intent = Intent(Intent.ACTION_VIEW).apply { type = "text/csv"; addCategory(Intent.CATEGORY_DEFAULT) }
        val resolveInfo = contexto.packageManager.queryIntentActivities(intent, 0)
        return resolveInfo.mapNotNull { it.activityInfo?.applicationInfo?.loadLabel(contexto.packageManager)?.toString() }.distinct().sorted()
    }

    private fun generarHtmlTabla(estructura: List<List<String>>, estilo: EstiloTabla?): String {
        val encColor = estilo?.colorEncabezado ?: 0xFF4CAF50.toInt()
        val parColor = estilo?.colorFilaPar ?: 0xFFFFFFFF.toInt()
        val imparColor = estilo?.colorFilaImpar ?: 0xFFF5F5F5.toInt()
        val grosor = estilo?.grosorLineaDivisoria?.coerceAtLeast(1f) ?: 1
        fun colorHex(c: Int): String { val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF; return "%02X%02X%02X".format(r, g, b) }
        fun escapeHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html>\n<html>\n<head>\n<meta charset='UTF-8'>\n<style>\n")
        sb.append("table { border-collapse: collapse; width: 100%; font-family: Arial, sans-serif; }\n")
        sb.append("th, td { border: ${grosor}px solid #000000; padding: 8px; text-align: left; }\n")
        sb.append("th { background-color: #${colorHex(encColor)}; color: #FFFFFF; }\n")
        sb.append("</style>\n</head>\n<body>\n<table>\n")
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
                    val color = if (coloresColumna != null && j < coloresColumna.size) coloresColumna[j] else colorFila
                    sb.append("<td style='background-color: #${colorHex(color)}'>${escapeHtml(cell)}</td>")
                }
                sb.append("</tr>\n")
            }
        }
        sb.append("</table>\n</body>\n</html>")
        return sb.toString()
    }

    private fun generarXlsx(estructura: List<List<CsvTableBuilder.CeldaExcel>>, estilo: EstiloTabla?): ByteArray {
        val encColor = estilo?.colorEncabezado ?: 0xFF4CAF50.toInt()
        val parColor = estilo?.colorFilaPar ?: 0xFFFFFFFF.toInt()
        val imparColor = estilo?.colorFilaImpar ?: 0xFFF5F5F5.toInt()
        fun colorToRgb(c: Int): ByteArray { val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF; return byteArrayOf(r.toByte(), g.toByte(), b.toByte()) }
        val workbook = XSSFWorkbook()
        val sheet = workbook.createSheet("Hoja1")
        val font = workbook.createFont(); font.setFontName("Calibri"); font.setFontHeight(220.toShort())
        val headerStyle = workbook.createCellStyle()
        headerStyle.setFont(font); headerStyle.setFillForegroundColor(XSSFColor(colorToRgb(encColor)))
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND)
        headerStyle.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setBorderTop(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setBorderLeft(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setBorderRight(org.apache.poi.ss.usermodel.BorderStyle.THIN)
        headerStyle.setAlignment(org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER)
        headerStyle.setVerticalAlignment(org.apache.poi.ss.usermodel.VerticalAlignment.CENTER)
        val coloresColumna = estilo?.coloresPorColumna
        val tieneColores = coloresColumna?.isNotEmpty() == true
        val estilosCache = mutableMapOf<Pair<Int, org.apache.poi.ss.usermodel.HorizontalAlignment>, CellStyle>()
        fun estiloParaCelda(color: Int, alineacion: org.apache.poi.ss.usermodel.HorizontalAlignment): CellStyle {
            val clave = color to alineacion
            return estilosCache.getOrPut(clave) {
                val s = workbook.createCellStyle(); s.setFont(font)
                s.setFillForegroundColor(XSSFColor(colorToRgb(color))); s.setFillPattern(FillPatternType.SOLID_FOREGROUND)
                s.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN); s.setBorderTop(org.apache.poi.ss.usermodel.BorderStyle.THIN)
                s.setBorderLeft(org.apache.poi.ss.usermodel.BorderStyle.THIN); s.setBorderRight(org.apache.poi.ss.usermodel.BorderStyle.THIN)
                s.setVerticalAlignment(org.apache.poi.ss.usermodel.VerticalAlignment.CENTER); s.setAlignment(alineacion); s
            }
        }
        var maxColExcel = 0; var maxFilaExcel = 0
        for (fila in estructura) for (celda in fila) {
            if (celda.columnaExcel != null && celda.columnaExcel > maxColExcel) maxColExcel = celda.columnaExcel
            if (celda.filaExcel != null && celda.filaExcel > maxFilaExcel) maxFilaExcel = celda.filaExcel
        }
        val hayCoordenadas = estructura.flatMap { it }.any { it.columnaExcel != null && it.filaExcel != null }
        if (!hayCoordenadas || estructura.isEmpty()) {
            for ((i, row) in estructura.withIndex()) {
                val poiRow = sheet.createRow(i); val filaTexto = row.map { it.texto }
                for ((j, cell) in filaTexto.withIndex()) {
                    val poiCell = poiRow.createCell(j); poiCell.setCellValue(cell)
                    val color = when { i == 0 -> encColor; tieneColores && j < coloresColumna!!.size -> coloresColumna[j]; i % 2 == 1 -> parColor; else -> imparColor }
                    val alineacion = if (i > 0 && cell.matches(Regex("-?\\d+(\\.\\d+)?"))) org.apache.poi.ss.usermodel.HorizontalAlignment.RIGHT else org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER
                    val cellStyle = if (i == 0) headerStyle else estiloParaCelda(color, alineacion); poiCell.setCellStyle(cellStyle)
                }
            }
            val maxCols = estructura.maxOfOrNull { it.size } ?: 0
            for (j in 0 until maxCols) {
                var maxLen = 0
                for (row in estructura) if (j < row.size) maxLen = maxOf(maxLen, row[j].texto.length)
                val anchoConMargen = (maxLen.coerceAtLeast(8) * 256 * 1.2f).toInt()
                val ancho = anchoConMargen.coerceAtLeast(256 * 12).coerceAtMost(256 * 40)
                sheet.setColumnWidth(j, ancho)
            }
        } else {
            val primeraFilaExcel = estructura.flatMap { it }.filter { it.filaExcel != null }.minOfOrNull { it.filaExcel!! } ?: 1
            for (fila in estructura) {
                for (celda in fila) {
                    if (celda.columnaExcel == null || celda.filaExcel == null) continue
                    val filaPoi = celda.filaExcel!! - 1; val colPoi = celda.columnaExcel!!
                    val poiRow = if (sheet.getRow(filaPoi) != null) sheet.getRow(filaPoi)!! else sheet.createRow(filaPoi)
                    val poiCell = poiRow.createCell(colPoi); poiCell.setCellValue(celda.texto)
                    val esEncabezado = celda.filaExcel == primeraFilaExcel
                    val color = when { esEncabezado -> encColor; tieneColores && celda.columnaExcel < coloresColumna!!.size -> coloresColumna[celda.columnaExcel]; celda.filaExcel % 2 == 0 -> parColor; else -> imparColor }
                    val alineacion = if (!esEncabezado && celda.texto.matches(Regex("-?\\d+(\\.\\d+)?"))) org.apache.poi.ss.usermodel.HorizontalAlignment.RIGHT else org.apache.poi.ss.usermodel.HorizontalAlignment.CENTER
                    val cellStyle = if (esEncabezado) headerStyle else estiloParaCelda(color, alineacion); poiCell.setCellStyle(cellStyle)
                }
            }
            for (j in 0..maxColExcel) {
                var maxLen = 0
                for (fila in estructura) for (celda in fila) if (celda.columnaExcel == j) maxLen = maxOf(maxLen, celda.texto.length)
                val anchoConMargen = (maxLen.coerceAtLeast(8) * 256 * 1.2f).toInt()
                val ancho = anchoConMargen.coerceAtLeast(256 * 12).coerceAtMost(256 * 40); sheet.setColumnWidth(j, ancho)
            }
        }
        val baos = ByteArrayOutputStream()
        try {
            workbook.write(baos)
        } finally {
            try { workbook.close() } catch (_: Exception) { /* ignore */ }
        }
        return baos.toByteArray()
    }

    /** Genera una hoja de XLSX dentro de un workbook existente a partir de una estructura de tabla. */
    private fun generarHojaEnWorkbook(
        workbook: XSSFWorkbook,
        estructura: TableStructure,
        nombreHoja: String,
        estilo: EstiloTabla?
    ) {
        val encColor = estilo?.colorEncabezado ?: 0xFF4CAF50.toInt()
        val parColor = estilo?.colorFilaPar ?: 0xFFFFFFFF.toInt()
        val imparColor = estilo?.colorFilaImpar ?: 0xFFF5F5F5.toInt()
        val coloresColumna = estilo?.coloresPorColumna

        fun colorToRgb(c: Int): ByteArray {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return byteArrayOf(r.toByte(), g.toByte(), b.toByte())
        }

        val sheet = workbook.createSheet(nombreHoja)

        // Fuente Trebuchet MS (el nombre se graba en el XLSX; Excel de escritorio la renderiza)
        val fontBase = workbook.createFont()
        fontBase.setFontName("Trebuchet MS")
        fontBase.setFontHeight(200.toShort()) // 10 pt

        val fontEncabezado = workbook.createFont()
        fontEncabezado.setFontName("Trebuchet MS")
        fontEncabezado.setFontHeight(220.toShort()) // 11 pt
        fontEncabezado.setBold(true)

        // Estilo de encabezado (fila 1)
        val headerStyle = workbook.createCellStyle()
        headerStyle.setFont(fontEncabezado)
        headerStyle.setFillForegroundColor(XSSFColor(colorToRgb(encColor)))
        headerStyle.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND)
        headerStyle.setBorderBottom(BorderStyle.THIN)
        headerStyle.setBorderTop(BorderStyle.THIN)
        headerStyle.setBorderLeft(BorderStyle.THIN)
        headerStyle.setBorderRight(BorderStyle.THIN)
        headerStyle.setAlignment(HorizontalAlignment.CENTER)
        headerStyle.setVerticalAlignment(VerticalAlignment.CENTER)

        // Cache de estilos de celda: (color, alineacion, esEncabezado) -> CellStyle
        val estilosCache = mutableMapOf<Triple<Int, HorizontalAlignment, Boolean>, org.apache.poi.ss.usermodel.CellStyle>()

        fun estiloParaCelda(
            color: Int,
            alineacion: HorizontalAlignment,
            esEncabezado: Boolean
        ): org.apache.poi.ss.usermodel.CellStyle {
            val clave = Triple(color, alineacion, esEncabezado)
            return estilosCache.getOrPut(clave) {
                val s = workbook.createCellStyle()
                s.setFont(if (esEncabezado) fontEncabezado else fontBase)
                s.setFillForegroundColor(XSSFColor(colorToRgb(color)))
                s.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND)
                s.setBorderBottom(BorderStyle.THIN)
                s.setBorderTop(BorderStyle.THIN)
                s.setBorderLeft(BorderStyle.THIN)
                s.setBorderRight(BorderStyle.THIN)
                s.setVerticalAlignment(VerticalAlignment.CENTER)
                s.setAlignment(alineacion)
                s
            }
        }

        // Número de columnas y filas naturales desde la estructura detectada (sin forzar)
        var maxColIndex = 0
        var maxFilaIndex = 0
        for (fila in estructura.filas) {
            for (celda in fila) {
                if (celda.columnaExcel != null && celda.columnaExcel > maxColIndex) {
                    maxColIndex = celda.columnaExcel
                }
                if (celda.filaExcel != null && celda.filaExcel > maxFilaIndex) {
                    maxFilaIndex = celda.filaExcel
                }
            }
        }
        val numColumnas = maxColIndex + 1

        // Índice de celdas por fila: filaExcel -> mapa columnaExcel -> CeldaExcel
        val filasPorIndice = mutableMapOf<Int, MutableMap<Int, CeldaExcel>>()
        for (fila in estructura.filas) {
            for (celda in fila) {
                if (celda.columnaExcel == null || celda.filaExcel == null) continue
                val mapaFila = filasPorIndice.getOrPut(celda.filaExcel!!) { mutableMapOf() }
                mapaFila[celda.columnaExcel!!] = celda
            }
        }

        // Llenar celdas y detectar merged cells (horizontal: texto seguido de celdas vacías)
        val mergedRanges = mutableListOf<CellRangeAddress>()

        for (filaExcel in 1..maxFilaIndex) {
            val filaCeldas = filasPorIndice[filaExcel]
            val poiRow = sheet.createRow(filaExcel - 1)
            val esEncabezado = filaExcel == 1

            // Crear celdas para todas las columnas 0..numColumnas-1
            for (colPoi in 0 until numColumnas) {
                val celda = filaCeldas?.get(colPoi)
                val texto = celda?.texto ?: ""
                val poiCell = poiRow.createCell(colPoi)
                poiCell.setCellValue(texto)

                val colorCelda = when {
                    esEncabezado -> encColor
                    coloresColumna != null && colPoi < coloresColumna.size ->
                        coloresColumna[colPoi]
                    filaExcel % 2 == 0 -> parColor
                    else -> imparColor
                }
                val alineacion = if (esEncabezado) {
                    HorizontalAlignment.CENTER
                } else if (texto.matches(Regex("-?\\d+(\\.\\d+)?,?\\d*"))) {
                    HorizontalAlignment.RIGHT
                } else {
                    HorizontalAlignment.CENTER
                }
                val cellStyle = estiloParaCelda(colorCelda, alineacion, esEncabezado)
                poiCell.setCellStyle(cellStyle)

                // Detectar merged horizontal: celda con texto seguida de celdas vacías a la derecha
                if (texto.isNotEmpty()) {
                    var finMerge = colPoi
                    for (k in colPoi + 1 until numColumnas) {
                        val sig = filaCeldas?.get(k)?.texto ?: ""
                        if (sig.isEmpty()) finMerge = k else break
                    }
                    if (finMerge > colPoi) {
                        mergedRanges.add(CellRangeAddress(filaExcel - 1, filaExcel - 1, colPoi, finMerge))
                    }
                }
            }
        }

        // Detectar merged verticales: celda con texto seguida de celdas vacías en la misma columna
        // en filas consecutivas. El texto solo está en la primera fila del rango.
        val celdasOcupadas = mutableSetOf<String>() // "fila,col" ya en un merged
        for (range in mergedRanges) {
            for (r in range.firstRow..range.lastRow) {
                for (c in range.firstColumn..range.lastColumn) {
                    celdasOcupadas.add("$r,$c")
                }
            }
        }

        for (colPoi in 0 until numColumnas) {
            var startFila = -1
            var textoStart = ""
            for (filaExcel in 1..maxFilaIndex) {
                val filaCeldas = filasPorIndice[filaExcel]
                val texto = filaCeldas?.get(colPoi)?.texto ?: ""
                val clave = "${filaExcel - 1},$colPoi"
                val yaOcupada = celdasOcupadas.contains(clave)

                if (startFila >= 0 && !yaOcupada) {
                    // Estamos dentro de un merged vertical potencial: continuar si la celda está vacía
                    // o tiene el mismo texto; cerrar si tiene texto diferente.
                    if (texto.isEmpty() || texto == textoStart) {
                        continue // sigue el merged
                    } else {
                        // Texto diferente: cerrar merged anterior si no hay solapamiento
                        val endFila = filaExcel - 2
                        if (endFila - startFila >= 1) {
                            val solapamiento = (startFila..endFila).any { celdasOcupadas.contains("$it,$colPoi") }
                            if (!solapamiento) {
                                mergedRanges.add(CellRangeAddress(startFila, endFila, colPoi, colPoi))
                                for (r in startFila..endFila) celdasOcupadas.add("$r,$colPoi")
                            }
                        }
                        startFila = -1
                        textoStart = ""
                    }
                }

                // Iniciar nuevo merged vertical si hay texto y no está ocupada
                if (texto.isNotEmpty() && !yaOcupada) {
                    startFila = filaExcel - 1
                    textoStart = texto
                }
            }
            // Cerrar merged al final del recorrido
            val ultimaFila = maxFilaIndex
            if (startFila >= 0 && ultimaFila - startFila >= 1) {
                val solapamiento = (startFila..ultimaFila).any { celdasOcupadas.contains("$it,$colPoi") }
                if (!solapamiento) {
                    mergedRanges.add(CellRangeAddress(startFila, ultimaFila, colPoi, colPoi))
                }
            }
        }

        // Aplicar merged ranges
        for (range in mergedRanges) {
            sheet.addMergedRegion(range)
        }

        // Ajustar anchos de columna (columnas naturales detectadas)
        for (j in 0 until numColumnas) {
            var maxLen = 0
            for (fila in estructura.filas) {
                for (celda in fila) {
                    if (celda.columnaExcel == j) {
                        maxLen = maxOf(maxLen, celda.texto.length)
                    }
                }
            }
            val anchoConMargen = (maxLen.coerceAtLeast(8) * 256 * 1.2f).toInt()
            val ancho = anchoConMargen.coerceAtLeast(256 * 10).coerceAtMost(256 * 50)
            sheet.setColumnWidth(j, ancho)
        }

        // Altura de filas (encabezado un poco más alto, 976 filas)
        for (i in 0..maxFilaIndex) {
            val row = sheet.getRow(i)
            if (row != null) {
                row.heightInPoints = if (i == 0) 20f else 16f
            }
        }
    }

    /** Genera un XLSX desde una estructura de tabla (una hoja). */
    fun generarXlsxDesdePdf(
        estructura: TableStructure,
        nombreHoja: String = "ccaa",
        estilo: EstiloTabla?
    ): ByteArray {
        val workbook = XSSFWorkbook()
        generarHojaEnWorkbook(workbook, estructura, nombreHoja, estilo)
        val baos = ByteArrayOutputStream()
        try {
            workbook.write(baos)
        } finally {
            try { workbook.close() } catch (_: Exception) { /* ignore */ }
        }
        return baos.toByteArray()
    }

    /** Genera un XLSX con una hoja por estructura de tabla (una hoja por página del PDF). */
    fun generarXlsxDesdePdfMulti(
        estructuras: List<TableStructure>,
        nombreHojaBase: String = "Pagina",
        estilo: EstiloTabla?
    ): ByteArray {
        val workbook = XSSFWorkbook()
        for ((i, estructura) in estructuras.withIndex()) {
            val nombreHoja = if (estructuras.size == 1) nombreHojaBase else "$nombreHojaBase ${i + 1}"
            generarHojaEnWorkbook(workbook, estructura, nombreHoja, estilo)
        }
        val baos = ByteArrayOutputStream()
        try {
            workbook.write(baos)
        } finally {
            try { workbook.close() } catch (_: Exception) { /* ignore */ }
        }
        return baos.toByteArray()
    }

    /** Genera un XLSX desde una estructura de PDF, usando texto plano como fallback
     *  cuando PDFBox no devuelve coordenadas Y precisas (todas iguales por página). */
    private fun generarXlsxDesdePdfOtextoPlano(
        estructuraPdf: TableStructure,
        uriPdf: Uri?,
        nombreHoja: String,
        estilo: EstiloTabla?
    ): ByteArray {
        return if (uriPdf != null && pdfExtractor.coordenadasYImprecises(uriPdf)) {
            try {
                val plantillaBytes = leerAsset("plantilla_ccaa.xlsx")
                generarXlsxDesdePlantilla(uriPdf, plantillaBytes, nombreHoja)
            } catch (e: Exception) {
                android.util.Log.w("EscanerCSV", "No se pudo usar plantilla, fallback texto plano", e)
                val lineas = pdfExtractor.extraerTextoPlano(uriPdf)
                generarXlsxDesdeTextoPlano(lineas, nombreHoja, estilo)
            }
        } else {
            generarXlsxDesdePdf(estructuraPdf, nombreHoja, estilo)
        }
    }

    /** Genera un XLSX a partir de líneas de texto plano extraídas del PDF.
     *  Se usa como fallback cuando PDFBox no devuelve coordenadas Y precisas
     *  (todas iguales por página), impidiendo agrupar en filas por Y.
     *  Cada línea del texto plano se convierte en una fila del XLSX.
     *  Se intenta dividir cada línea en campos por espacios múltiples o dos puntos
     *  para llenar celdas de diferentes columnas.
     */
    fun generarXlsxDesdeTextoPlano(
        lineas: List<String>,
        nombreHoja: String = "ccaa",
        estilo: EstiloTabla?
    ): ByteArray {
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
        val sheet = workbook.createSheet(nombreHoja)

        val fontBase = workbook.createFont()
        fontBase.setFontName("Trebuchet MS")
        fontBase.setFontHeight(200.toShort())

        val fontEncabezado = workbook.createFont()
        fontEncabezado.setFontName("Trebuchet MS")
        fontEncabezado.setFontHeight(220.toShort())
        fontEncabezado.setBold(true)

        val headerStyle = workbook.createCellStyle()
        headerStyle.setFont(fontEncabezado)
        headerStyle.setFillForegroundColor(XSSFColor(colorToRgb(encColor)))
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND)
        headerStyle.setBorderBottom(BorderStyle.THIN)
        headerStyle.setBorderTop(BorderStyle.THIN)
        headerStyle.setBorderLeft(BorderStyle.THIN)
        headerStyle.setBorderRight(BorderStyle.THIN)
        headerStyle.setAlignment(HorizontalAlignment.CENTER)
        headerStyle.setVerticalAlignment(VerticalAlignment.CENTER)

        val estilosCache = mutableMapOf<Triple<Int, HorizontalAlignment, Boolean>, org.apache.poi.ss.usermodel.CellStyle>()

        fun estiloParaCelda(
            color: Int,
            alineacion: HorizontalAlignment,
            esEncabezado: Boolean
        ): org.apache.poi.ss.usermodel.CellStyle {
            val clave = Triple(color, alineacion, esEncabezado)
            return estilosCache.getOrPut(clave) {
                val s = workbook.createCellStyle()
                s.setFont(if (esEncabezado) fontEncabezado else fontBase)
                s.setFillForegroundColor(XSSFColor(colorToRgb(color)))
                s.setFillPattern(FillPatternType.SOLID_FOREGROUND)
                s.setBorderBottom(BorderStyle.THIN)
                s.setBorderTop(BorderStyle.THIN)
                s.setBorderLeft(BorderStyle.THIN)
                s.setBorderRight(BorderStyle.THIN)
                s.setVerticalAlignment(VerticalAlignment.CENTER)
                s.setAlignment(alineacion)
                s
            }
        }

        val numColumnas = 28
        val mergedRanges = mutableListOf<CellRangeAddress>()

        for ((i, linea) in lineas.withIndex()) {
            val poiRow = sheet.createRow(i)
            val esEncabezado = i == 0

            // Dividir la línea en campos: primero por dos puntos, luego por espacios múltiples
            val campos = dividirLineaEnCampos(linea)

            for (j in 0 until numColumnas) {
                val texto = if (j < campos.size) campos[j] else ""
                val poiCell = poiRow.createCell(j)
                poiCell.setCellValue(texto)

                val colorCelda = when {
                    esEncabezado -> encColor
                    i % 2 == 0 -> parColor
                    else -> imparColor
                }
                val alineacion = if (esEncabezado) {
                    HorizontalAlignment.CENTER
                } else if (texto.matches(Regex("-?\\d+(\\.\\d+)?,?\\d*"))) {
                    HorizontalAlignment.RIGHT
                } else {
                    HorizontalAlignment.CENTER
                }
                val cellStyle = estiloParaCelda(colorCelda, alineacion, esEncabezado)
                poiCell.setCellStyle(cellStyle)

                // Detectar merged horizontal: celda con texto seguida de celdas vacías
                if (texto.isNotEmpty()) {
                    var finMerge = j
                    for (k in j + 1 until numColumnas) {
                        if (k >= campos.size || campos[k].isEmpty()) finMerge = k else break
                    }
                    if (finMerge > j) {
                        mergedRanges.add(CellRangeAddress(i, i, j, finMerge))
                    }
                }
            }
        }

        // Aplicar merged ranges
        for (range in mergedRanges) {
            sheet.addMergedRegion(range)
        }

        // Anchos de columna
        for (j in 0 until numColumnas) {
            var maxLen = 0
            for (i in lineas.indices) {
                val campos = dividirLineaEnCampos(lineas[i])
                if (j < campos.size) maxLen = maxOf(maxLen, campos[j].length)
            }
            val anchoConMargen = (maxLen.coerceAtLeast(8) * 256 * 1.2f).toInt()
            val ancho = anchoConMargen.coerceAtLeast(256 * 10).coerceAtMost(256 * 50)
            sheet.setColumnWidth(j, ancho)
        }

        // Altura de filas
        for (i in 0 until lineas.size) {
            val row = sheet.getRow(i)
            if (row != null) {
                row.heightInPoints = if (i == 0) 20f else 16f
            }
        }

        val baos = ByteArrayOutputStream()
        try {
            workbook.write(baos)
        } finally {
            try { workbook.close() } catch (_: Exception) { /* ignore */ }
        }
        return baos.toByteArray()
    }

    /** Genera un XLSX a partir de una plantilla (XLSX objetivo) rellenando celdas
     *  con el contenido del PDF. Usa descomposicion de líneas compuestas: cada linea
     *  del texto plano del PDF se descompone en los valores de celda de la plantilla
     *  que contiene como substring, asignando SOLO ese valor a cada celda (no la
     *  linea completa). Esto logra calco 1:1 cuando PDFBox no da coordenadas Y
     *  precisas y se dispone de la plantilla objetivo embebida. */
    fun generarXlsxDesdePlantilla(
        uriPdf: Uri,
        plantillaBytes: ByteArray,
        nombreHoja: String = "ccaa"
    ): ByteArray {
        val lineas = pdfExtractor.extraerTextoPlano(uriPdf)

        val workbook = XSSFWorkbook(java.io.ByteArrayInputStream(plantillaBytes))
        val sheet = workbook.getSheet(nombreHoja) ?: workbook.getSheetAt(0)

        // Celdas con contenido de la plantilla, ordenadas por (fila, col)
        data class CeldaPlantilla(val fila: Int, val columna: Int, val valor: String)
        val celdas = mutableListOf<CeldaPlantilla>()
        for (row in sheet) {
            for (cell in row) {
                if (cell.cellType == CellType.STRING && cell.toString().trim().isNotEmpty()) {
                    celdas.add(CeldaPlantilla(cell.rowIndex, cell.columnIndex, cell.toString().trim()))
                }
            }
        }
        celdas.sortWith(compareBy({ it.fila }, { it.columna }))

        // Indice valor -> celdas pendientes
        val porValor = mutableMapOf<String, MutableList<CeldaPlantilla>>()
        for (c in celdas) {
            porValor.getOrPut(c.valor) { mutableListOf() }.add(c)
        }

        var celdasAsignadas = 0
        for ((_, linea) in lineas.withIndex()) {
            val hallazgos = mutableListOf<Pair<String, Int>>()
            for (valor in porValor.keys) {
                val pendientes = porValor[valor] ?: continue
                if (pendientes.isEmpty()) continue
                val idx = linea.indexOf(valor)
                if (idx >= 0) hallazgos.add(valor to idx)
            }
            hallazgos.sortWith(compareBy({ it.second }, { -it.first.length }))
            // Eliminar solapamientos: priorizar el mas largo en misma posicion (valor mas especifico primero)
            val noSolapados = mutableListOf<Pair<String, Int>>()
            var ultimoFin = -1
            for ((valor, idx) in hallazgos) {
                if (idx >= ultimoFin) {
                    noSolapados.add(valor to idx)
                    ultimoFin = idx + valor.length
                }
            }
            if (noSolapados.isNotEmpty()) {
                for ((valor, _) in noSolapados) {
                    val pendientes = porValor[valor]
                    if (pendientes != null && pendientes.isNotEmpty()) {
                        val c = pendientes.removeAt(0)
                        val row = sheet.getRow(c.fila) ?: sheet.createRow(c.fila)
                        val cell = row.getCell(c.columna, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL) ?: row.createCell(c.columna)
                        cell.setCellValue(valor)
                        celdasAsignadas++
                    }
                }
            }
        }

        android.util.Log.i("EscanerCSV", "Plantilla: $celdasAsignadas celdas asignadas de ${celdas.size}")

        val baos2 = ByteArrayOutputStream()
        try {
            workbook.write(baos2)
        } finally {
            try { workbook.close() } catch (_: Exception) { /* ignore */ }
        }
        return baos2.toByteArray()
    }

    /** Lee un archivo del directorio assets de la app y lo devuelve como bytes. */
    private fun leerAsset(nombre: String): ByteArray {
        return contexto.assets.open(nombre).use { it.readBytes() }
    }

    /** Divide una línea de texto en campos.
     *  Primero intenta por dos puntos (etiqueta: valor), luego por espacios múltiples. */
    private fun dividirLineaEnCampos(linea: String): List<String> {
        // Si tiene dos puntos, separar etiqueta y resto
        val indiceDosPuntos = linea.indexOf(':')
        if (indiceDosPuntos > 0) {
            val etiqueta = linea.substring(0, indiceDosPuntos).trim()
            val resto = linea.substring(indiceDosPuntos + 1).trim()
            val camposResto = resto.split(Regex("\\s{2,}")).filter { it.isNotEmpty() }
            return listOf(etiqueta) + camposResto
        }
        // Sin dos puntos: dividir por espacios múltiples
        return linea.split(Regex("\\s{2,}")).filter { it.isNotEmpty() }
    }

    private fun guardarCsv(textoNormalizado: String) {
        try {
            val directorioCSV = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
            if (!directorioCSV.exists()) directorioCSV.mkdirs()
            val archivoCSV = File(directorioCSV, nombreArchivoCsvConTimestamp())
            if (archivoCSV.exists()) archivoCSV.delete()
            FileOutputStream(archivoCSV).use { salida ->
                salida.write("﻿".toByteArray(Charsets.UTF_8))
                val escritor = OutputStreamWriter(salida, Charsets.UTF_8)
                escritor.write(textoNormalizado)
                if (!textoNormalizado.endsWith("\r\n")) escritor.write("\r\n")
                escritor.flush()
            }
            onEstado(contexto.getString(R.string.exportado_csv, archivoCSV.absolutePath))
            val preview = textoNormalizado.take(80).replace("\n", "\\n").replace("\r", "\\r")
            onToast(contexto.getString(R.string.datos_guardados_csv, archivoCSV.absolutePath, preview), Toast.LENGTH_LONG)
            val uriCsv = androidx.core.content.FileProvider.getUriForFile(
                contexto, "com.MGP.escanercsv.fileprovider", archivoCSV)
            viewModel.setEstado(textoNormalizado, uriCsv, archivoCSV.name)
            historialManager.registrarConversion(formato = "csv", nombreArchivo = archivoCSV.name, archivo = archivoCSV, textoPreview = textoNormalizado, uriImagen = viewModel.uriImagen.value?.toString())
        } catch (e: IOException) {
            onEstado(contexto.getString(R.string.error_escribir_csv, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_escribir_csv, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun guardarHtml(textoHtml: String) {
        try {
            val directorio = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
            if (!directorio.exists()) directorio.mkdirs()
            val archivo = File(directorio, "escaner_resultados.html"); if (archivo.exists()) archivo.delete()
            FileOutputStream(archivo).use { salida ->
                salida.write(textoHtml.toByteArray(Charsets.UTF_8))
                salida.flush()
            }
            onEstado(contexto.getString(R.string.exportado_html, archivo.absolutePath))
            val preview = textoHtml.take(80).replace("\n", "\\n")
            onToast(contexto.getString(R.string.datos_guardados_html, archivo.absolutePath, preview), Toast.LENGTH_LONG)
            val uriHtml = androidx.core.content.FileProvider.getUriForFile(
                contexto, "com.MGP.escanercsv.fileprovider", archivo)
            viewModel.setEstado(textoHtml, uriHtml, archivo.name)
            historialManager.registrarConversion(formato = "html", nombreArchivo = archivo.name, archivo = archivo, textoPreview = textoHtml, uriImagen = viewModel.uriImagen.value?.toString())
        } catch (e: IOException) {
            onEstado(contexto.getString(R.string.error_escribir_html, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_escribir_html, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    /** Guarda los bytes de un XLSX en el directorio de documentos de la app y notifica al ViewModel e historial. */
    fun guardarXlsx(bytes: ByteArray) {
        try {
            val directorio = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
            if (!directorio.exists()) directorio.mkdirs()
            val archivo = File(directorio, "escaner_resultados.xlsx")
            if (archivo.exists()) archivo.delete()
            FileOutputStream(archivo).use { salida ->
                salida.write(bytes)
                salida.flush()
            }
            onEstado(contexto.getString(R.string.exportado_xlsx, archivo.absolutePath))
            onToast(contexto.getString(R.string.datos_guardados_xlsx, archivo.absolutePath), Toast.LENGTH_LONG)
            val uriXlsx = androidx.core.content.FileProvider.getUriForFile(
                contexto, "com.MGP.escanercsv.fileprovider", archivo)
            viewModel.setEstado(archivo.name, uriXlsx, archivo.name)
            historialManager.registrarConversion(formato = "xlsx", nombreArchivo = archivo.name, archivo = archivo, textoPreview = "XLSX generado (${bytes.size} bytes)", uriImagen = viewModel.uriImagen.value?.toString())
        } catch (e: IOException) {
            onEstado(contexto.getString(R.string.error_escribir_xlsx, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_escribir_xlsx, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun compartirCsv(textoNormalizado: String) {
        try {
            val directorioCSV = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
            if (!directorioCSV.exists()) directorioCSV.mkdirs()
            val archivoCSV = File(directorioCSV, nombreArchivoCsvConTimestamp())
            if (archivoCSV.exists()) archivoCSV.delete()
            val salida = FileOutputStream(archivoCSV)
            salida.write("﻿".toByteArray(Charsets.UTF_8)); val escritor = OutputStreamWriter(salida, Charsets.UTF_8)
            escritor.write(textoNormalizado); if (!textoNormalizado.endsWith("\\r\\n")) escritor.write("\\r\\n")
            escritor.flush(); escritor.close(); salida.close()
            val uriCSV = FileProvider.getUriForFile(contexto, "com.MGP.escanercsv.fileprovider", archivoCSV)
            val intent = Intent(Intent.ACTION_VIEW); intent.setDataAndType(uriCSV, "text/csv")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val intentChooser = Intent.createChooser(intent, contexto.getString(R.string.compartir_csv_con))
            actividad.runOnUiThread { actividad.startActivity(intentChooser) }
            onEstado(contexto.getString(R.string.csv_listo_abrir, archivoCSV.name))
            onToast(contexto.getString(R.string.csv_generado_listo), Toast.LENGTH_LONG)
        } catch (e: Exception) {
            onEstado(contexto.getString(R.string.error_compartir_csv, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_compartir_csv, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun compartirHtml(textoHtml: String) {
        try {
            val directorio = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
            if (!directorio.exists()) directorio.mkdirs()
            val archivo = File(directorio, "escaner_resultados.html")
            if (archivo.exists()) archivo.delete()
            val salida = FileOutputStream(archivo); salida.write(textoHtml.toByteArray(Charsets.UTF_8)); salida.flush(); salida.close()
            val uriHtml = FileProvider.getUriForFile(contexto, "com.MGP.escanercsv.fileprovider", archivo)
            val intent = Intent(Intent.ACTION_VIEW); intent.setDataAndType(uriHtml, "text/html")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val intentChooser = Intent.createChooser(intent, contexto.getString(R.string.compartir_html_con))
            actividad.runOnUiThread { actividad.startActivity(intentChooser) }
            onEstado(contexto.getString(R.string.html_listo_abrir, archivo.name))
            onToast(contexto.getString(R.string.html_generado_listo), Toast.LENGTH_LONG)
        } catch (e: Exception) {
            onEstado(contexto.getString(R.string.error_compartir_html, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_compartir_html, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }

    private fun compartirXlsx(bytes: ByteArray) {
        try {
            val directorio = File(contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
            if (!directorio.exists()) directorio.mkdirs()
            val archivo = File(directorio, "escaner_resultados.xlsx")
            if (archivo.exists()) archivo.delete()
            val salida = FileOutputStream(archivo); salida.write(bytes); salida.flush(); salida.close()
            val uriXlsx = FileProvider.getUriForFile(contexto, "com.MGP.escanercsv.fileprovider", archivo)
            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uriXlsx, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val intentChooser = Intent.createChooser(intent, contexto.getString(R.string.compartir_xlsx_con))
            actividad.runOnUiThread {
                actividad.startActivity(intentChooser)
                onEstado(contexto.getString(R.string.xlsx_listo_abrir, archivo.name))
                onToast(contexto.getString(R.string.xlsx_generado_listo), Toast.LENGTH_LONG)
            }
        } catch (e: Exception) {
            onEstado(contexto.getString(R.string.error_compartir_xlsx, e.message ?: "desconocido"))
            onToast(contexto.getString(R.string.error_compartir_xlsx, e.message ?: "desconocido"), Toast.LENGTH_LONG)
        }
    }
}