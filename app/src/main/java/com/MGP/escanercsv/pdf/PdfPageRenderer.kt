package com.MGP.escanercsv.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Utilidad para renderizar páginas de un archivo PDF a Bitmap.
 *
 * Requiere API 21+ (el proyecto usa minSdk 29, por lo que es compatible).
 *
 * Uso:
 *   val renderer = PdfPageRenderer(contexto)
 *   val bitmap = renderer.renderizarPagina(uriPdf, numeroPagina = 0, anchoMaximo = 2400)
 *
 * El PDF se copia primero a un archivo temporal porque PdfRenderer necesita
 * un ParcelFileDescriptor seekable (no funciona directamente con content:// URI).
 */
class PdfPageRenderer(private val contexto: Context) {

    companion object {
        private const val ARCHIVO_TEMP_PREFIJO = "escanercsv_pdf_"
        private const val ANCHO_MAXIMO_POR_DEFECTO = 2400
    }

    /** Número total de páginas del PDF. */
    fun contarPaginas(uri: Uri): Int {
        val fd = abrirDescriptor(uri)
        var renderer: PdfRenderer? = null
        return try {
            renderer = PdfRenderer(fd)
            renderer.pageCount
        } finally {
            cerrarRenderer(renderer)
            fd.close()
        }
    }

    /**
     * Renderiza una página del PDF a Bitmap.
     *
     * @param uri URI del PDF (content:// o file://)
     * @param numeroPagina índice de página (0-based)
     * @param anchoMaximo ancho máximo del bitmap resultante (se escala proporcionalmente)
     * @return Bitmap renderizado o null si la página no existe
     */
    fun renderizarPagina(uri: Uri, numeroPagina: Int, anchoMaximo: Int = ANCHO_MAXIMO_POR_DEFECTO): Bitmap? {
        val fd = abrirDescriptor(uri)
        var renderer: PdfRenderer? = null
        return try {
            renderer = PdfRenderer(fd)
            return try {
                if (numeroPagina < 0 || numeroPagina >= renderer!!.pageCount) {
                    null
                } else {
                    val pagina = renderer!!.openPage(numeroPagina)
                    return try {
                        val anchoPagina = pagina.width
                        val altoPagina = pagina.height

                        // Calcular tamaño de renderizado respetando anchoMaximo
                        var anchoRender = anchoPagina
                        var altoRender = altoPagina
                        if (anchoPagina > anchoMaximo) {
                            val escala = anchoMaximo.toFloat() / anchoPagina
                            anchoRender = anchoMaximo
                            altoRender = (altoPagina * escala).toInt()
                        }

                        val bitmap = Bitmap.createBitmap(anchoRender, altoRender, Bitmap.Config.ARGB_8888)
                        pagina.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    } finally {
                        pagina.close()
                    }
                }
            } finally {
                cerrarRenderer(renderer)
            }
        } finally {
            fd.close()
        }
    }

    /** Abre un ParcelFileDescriptor seekable a partir de un URI (copia a temp si es content://). */
    private fun abrirDescriptor(uri: Uri): ParcelFileDescriptor {
        return when (uri.scheme) {
            "file" -> uri.path?.let { path ->
                ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            } ?: run {
                // URI file:// sin ruta: intentar abrir como content://
                val archivoTemp = copiarUriATemp(uri)
                ParcelFileDescriptor.open(archivoTemp, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            "content", null -> {
                val archivoTemp = copiarUriATemp(uri)
                ParcelFileDescriptor.open(archivoTemp, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            else -> throw IllegalArgumentException("Esquema de URI no soportado: ${uri.scheme}")
        }
    }

    /** Copia el contenido de un URI de content:// a un archivo temporal. */
    private fun copiarUriATemp(uri: Uri): File {
        val archivo = File(contexto.cacheDir, "${ARCHIVO_TEMP_PREFIJO}${System.currentTimeMillis()}.pdf")
        contexto.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(archivo).use { output ->
                input.copyTo(output, 8192)
            }
        } ?: throw IOException("No se pudo abrir el flujo de entrada para $uri")
        return archivo
    }

    private fun cerrarRenderer(renderer: PdfRenderer?) {
        try { renderer?.close() } catch (_: Exception) { /* ignore */ }
    }

    /** Limpia archivos temporales de PDF previos. */
    fun limpiarTemporales() {
        contexto.cacheDir.listFiles()
            ?.filter { it.name.startsWith(ARCHIVO_TEMP_PREFIJO) && it.name.endsWith(".pdf") }
            ?.forEach { it.delete() }
    }
}
