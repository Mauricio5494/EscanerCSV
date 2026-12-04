package com.MGP.escanercsv.pdf

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import com.MGP.escanercsv.tabla.TableDetector
import com.MGP.escanercsv.tabla.TableDetector.CeldaExcel
import com.MGP.escanercsv.tabla.TableDetector.CoordenadasExcel
import com.MGP.escanercsv.tabla.TableDetector.TableStructure
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.IOException

class PdfTableExtractor(private val contexto: Context) {

    private val TAG = "PdfTableExtractor"
    private val contentResolver: ContentResolver = contexto.contentResolver

    /** Cache de documentos PDF abiertos por URI, para evitar recargar el mismo PDF
     *  en cada operación (copia a temp + PDDocument.load son costosas en Android). */
    private val documentosAbiertos = mutableMapOf<Uri, PDDocument>()
    /** Archivos temporales creados para URIs content://, asociados a su URI para poder borrarlos al cerrar. */
    private val archivosTempPorUri = mutableMapOf<Uri, File>()

    init {
        // pdfbox-android requiere inicializar el cargador de recursos con el Context de Android
        // antes de cargar documentos que usen fuentes embebidas o imágenes XObject.
        // Sin esto, PDFTextStripper.<clinit> falla con NPE al no encontrar recursos (BidiMirroring.txt).
        PDFBoxResourceLoader.init(contexto.applicationContext)
    }

    /** Cierra todos los documentos PDF abiertos y borra sus archivos temporales.
     *  Debe llamarse cuando se abre un nuevo PDF o cuando el fragmento se destruye,
     *  para evitar fugas de memoria y archivos temporales huérfanos. */
    fun cerrarTodosLosDocumentos() {
        for ((uri, doc) in documentosAbiertos) {
            try { doc.close() } catch (_: Exception) { /* ignore */ }
            archivosTempPorUri[uri]?.delete()
        }
        documentosAbiertos.clear()
        archivosTempPorUri.clear()
    }

    /** Cierra el documento asociado a una URI específica y borra su archivo temporal. */
    fun cerrarDocumento(uri: Uri) {
        documentosAbiertos[uri]?.let { doc ->
            try { doc.close() } catch (_: Exception) { /* ignore */ }
        }
        archivosTempPorUri[uri]?.delete()
        documentosAbiertos.remove(uri)
        archivosTempPorUri.remove(uri)
    }

    /** Obtiene un PDDocument abierto para la URI, reusando el cache si ya existe.
     *  El documento permanece abierto para reuso posterior; usar cerrarDocumento(uri)
     *  o cerrarTodosLosDocumentos() para liberarlo. */
    private fun obtenerDocumento(uri: Uri): PDDocument {
        return documentosAbiertos.getOrPut(uri) {
            val path = uri.path
            Log.d(TAG, "abrirDocumento: uri=$uri path=$path cacheMiss=true")
            val doc = if (path != null && File(path).exists()) {
                Log.d(TAG, "abrirDocumento: abriendo desde archivo local File(path)")
                PDDocument.load(File(path))
            } else {
                Log.d(TAG, "abrirDocumento: copiando URI content:// a temp")
                val archivoTemp = copiarUriATemp(uri)
                Log.d(TAG, "abrirDocumento: temp creado=${archivoTemp.absolutePath} tamaño=${archivoTemp.length()}")
                archivosTempPorUri[uri] = archivoTemp
                PDDocument.load(archivoTemp)
            }
            Log.d(TAG, "abrirDocumento: PDDocument.load OK para $uri")
            doc
        }
    }

    /** Extrae texto con coordenadas de un archivo PDF usando Apache PDFBox. *
     *  @param uri URI del archivo PDF (content:// o file://)
     *  @return Lista de textos con sus coordenadas, ordenados de arriba a abajo, izquierda a derecha
     *  @throws IOException si el PDF no se puede leer
     */
    fun extraerTextoConCoordenadas(uri: Uri): List<TextoConCoordenadas> {
        val documento = obtenerDocumento(uri)
        return try {
            val resultados = mutableListOf<TextoConCoordenadas>()
            var paginaIndex = 0

            for (pagina in documento.pages) {
                val resultadosPagina = extraerTextoDePagina(pagina, paginaIndex, documento)
                resultados.addAll(resultadosPagina)
                paginaIndex++
            }

            resultados.sortedWith(compareBy({ it.y }, { it.x }))
        } finally {
            // El documento se mantiene en cache para reuso; se cierra con cerrarDocumento(uri) o cerrarTodosLosDocumentos()
        }
    }

    private fun extraerTextoDePagina(
        pagina: PDPage,
        paginaIndex: Int,
        documento: PDDocument
    ): List<TextoConCoordenadas> {
        val resultados = mutableListOf<TextoConCoordenadas>()

        val reconocedor = object : PDFTextStripper() {
            override fun processTextPosition(position: TextPosition) {
                val texto = position.getUnicode()
                if (texto?.isNotEmpty() == true && texto.trim().isNotEmpty()) {
                    // Invertir Y: PDF usa origen abajo-izquierda, Android usa arriba-izquierda
                    val altoPagina = pagina.mediaBox.height.toFloat()
                    resultados.add(TextoConCoordenadas(
                        texto = texto,
                        x = position.getX(),
                        y = altoPagina - position.getY(),
                        ancho = position.getWidth(),
                        alto = position.getHeight()
                    ))
                }
            }
        }

        try {
            reconocedor.setStartPage(paginaIndex + 1)
            reconocedor.setEndPage(paginaIndex + 1)
            reconocedor.getText(documento)
        } catch (e: Exception) {
            Log.w(TAG, "Error extrayendo texto de página $paginaIndex", e)
        }

        return resultados
    }

    /** Detecta si un PDF contiene texto embebido (no es una imagen escaneada). *
     *  Retorna true si el PDF tiene texto que se puede extraer directamente.
     */
    fun esPdfConTextoEmbebido(uri: Uri): Boolean {
        val documento = obtenerDocumento(uri)
        return try {
            var tieneTexto = false
            var paginaIndex = 0
            for (pagina in documento.pages) {
                val stripper = PDFTextStripper()
                stripper.setStartPage(paginaIndex + 1)
                stripper.setEndPage(paginaIndex + 1)
                val texto = stripper.getText(documento)
                if (texto.trim().isNotEmpty()) {
                    tieneTexto = true
                    break
                }
                paginaIndex++
            }
            tieneTexto
        } finally {
            // El documento se mantiene en cache
        }
    }

    /** Extrae tablas de un PDF usando detección de coordenadas de texto.
     *  Procesa cada página por separado y devuelve una tabla por bloque válido
     *  (>= 2 filas y >= 2 columnas), evitando mezclar tablas de páginas distintas
     *  en una misma estructura. */
    fun extraerTablaDePdf(uri: Uri): List<TableStructure> {
        val uriString = uri.toString()
        val esPdf = uriString.lowercase().endsWith(".pdf")

        if (!esPdf) return emptyList()

        val documento = obtenerDocumento(uri)
        return try {
            // Primero verificar si tiene texto embebido
            var tieneTexto = false
            var paginaIndex = 0
            for (pagina in documento.pages) {
                val stripper = PDFTextStripper()
                stripper.setStartPage(paginaIndex + 1)
                stripper.setEndPage(paginaIndex + 1)
                val texto = stripper.getText(documento)
                if (texto.trim().isNotEmpty()) {
                    tieneTexto = true
                    break
                }
                paginaIndex++
            }

            if (!tieneTexto) {
                // Es un PDF escaneado, no hay texto embebido
                emptyList()
            } else {
                val tablas = mutableListOf<TableStructure>()
                paginaIndex = 0
                for (pagina in documento.pages) {
                    val tablasPagina = extraerTablaDePagina(documento, pagina, paginaIndex)
                    tablas.addAll(tablasPagina)
                    paginaIndex++
                }
                tablas
            }
        } finally {
            // El documento se mantiene en cache
        }
    }

    /** Extrae tablas de una página específica del PDF usando coordenadas X/Y. */
    private fun extraerTablaDePagina(documento: PDDocument, pagina: PDPage, paginaIndex: Int): List<TableStructure> {
        val resultadosPagina = extraerTextoDePagina(pagina, paginaIndex, documento)
        Log.d(TAG, "extraerTablaDePagina: paginaIndex=$paginaIndex textosExtraidos=${resultadosPagina.size}")
        if (resultadosPagina.isEmpty()) {
            Log.w(TAG, "extraerTablaDePagina: no se extrajo texto de la pagina $paginaIndex")
            return emptyList()
        }
        val ordenados = resultadosPagina.sortedWith(compareBy({ it.y }, { it.x }))
        val resultado = construirTablaDesdeTextoConCoordenadas(ordenados, 0)
        Log.d(TAG, "extraerTablaDePagina: paginaIndex=$paginaIndex tablasDevueltas=${resultado.size}")
        return resultado
    }

    /** Extrae tablas de una página específica de un PDF usando coordenadas X/Y.
     *  Abre el documento, procesa solo la página indicada (0-based) y lo cierra.
     *  Se usa para procesar solo la página que el usuario está viendo. */
    fun extraerTablaDePaginaUri(uri: Uri, paginaIndex: Int): List<TableStructure> {
        val uriString = uri.toString()
        Log.d(TAG, "extraerTablaDePaginaUri: uri=$uriString paginaIndex=$paginaIndex")
        val esPdf = uriString.lowercase().endsWith(".pdf")
        if (!esPdf) {
            Log.w(TAG, "extraerTablaDePaginaUri: la URI no termina en .pdf, se intenta abrir igual (content:// sin extensión)")
        }

        val documento = obtenerDocumento(uri)
        Log.d(TAG, "extraerTablaDePaginaUri: documento obtenido OK (cache=${documentosAbiertos.containsKey(uri)})")
        val resultado: List<TableStructure> = try {
            val paginas = documento.pages.toList()
            Log.d(TAG, "extraerTablaDePaginaUri: total paginas=${paginas.size}")
            if (paginaIndex < 0 || paginaIndex >= paginas.size) {
                Log.e(TAG, "extraerTablaDePaginaUri: paginaIndex $paginaIndex fuera de rango (0..${paginas.size - 1})")
                emptyList()
            } else {
                val pagina = paginas[paginaIndex]
                val tablas = extraerTablaDePagina(documento, pagina, paginaIndex)
                Log.d(TAG, "extraerTablaDePaginaUri: tablas detectadas=${tablas.size}")
                tablas
            }
        } finally {
            // El documento se mantiene en cache para reuso en la siguiente página o exportación
        }
        return resultado
    }

    /** Copia el contenido de un URI de content:// a un archivo temporal. */
    private fun copiarUriATemp(uri: Uri): File {
        val archivo = File(contexto.cacheDir, "escanercsv_pdf_${System.currentTimeMillis()}.pdf")
        contentResolver.openInputStream(uri)?.use { input ->
            java.io.FileOutputStream(archivo).use { output ->
                input.copyTo(output, 8192)
            }
        } ?: throw IOException("No se pudo abrir el flujo de entrada para $uri")
        return archivo
    }

    /** Extrae texto plano del PDF sin coordenadas (líneas en orden de lectura).
     *  Se usa como fallback cuando PDFBox no devuelve coordenadas Y precisas
     *  (todas iguales por página), lo que impide agrupar en filas por Y. */
    fun extraerTextoPlano(uri: Uri): List<String> {
        val documento = obtenerDocumento(uri)
        return try {
            val stripper = PDFTextStripper()
            val texto = stripper.getText(documento)
            texto.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
        } finally {
            // El documento se mantiene en cache
        }
    }

    /** Detecta si las coordenadas Y extraídas por PDFBox son imprecisas
     *  (todos los fragmentos de una misma página tienen Y idéntico o muy similar),
     *  lo que impide agrupar en filas por Y. */
    fun coordenadasYImprecises(uri: Uri): Boolean {
        val documento = obtenerDocumento(uri)
        return try {
            var impreciso = false
            for (pagina in documento.pages) {
                val ys = mutableSetOf<Float>()
                val reconocedor = object : PDFTextStripper() {
                    override fun processTextPosition(position: TextPosition) {
                        val t = position.getUnicode()
                        if (t.isNotEmpty() && t.trim().isNotEmpty()) {
                            val altoPagina = pagina.mediaBox.height.toFloat()
                            ys.add(altoPagina - position.getY())
                        }
                    }
                }
                reconocedor.setStartPage(documento.pages.indexOf(pagina) + 1)
                reconocedor.setEndPage(documento.pages.indexOf(pagina) + 1)
                reconocedor.getText(documento)
                if (ys.size <= 1) {
                    impreciso = true
                    break
                }
            }
            impreciso
        } finally {
            // El documento se mantiene en cache
        }
    }

    companion object {
        @JvmStatic
        fun create(contexto: Context): PdfTableExtractor {
            return PdfTableExtractor(contexto)
        }
    }
}
