package com.MGP.escanercsv.ocr

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Implementación de OcrEngine usando Tesseract (tess-two).
 *
 * Requiere archivos .traineddata empaquetados en assets/tessdata/ que se copian
 * al almacenamiento interno en el primer uso. El reconocimiento es 100% offline.
 *
 * TessBaseAPI no es thread-safe y su inicialización es costosa, por tanto se
 * gestiona como singleton perezoso desde OcrManager.
 */
class OcrTesseract(private val contexto: Context) : OcrEngine {

    private companion object {
        private const val TAG = "OcrTesseract"
        private const val TESSDATA_DIR_NAME = "tessdata"
        private const val IDIOMA_SPANISH = "spa"
        private const val IDIOMA_ENGLISH = "eng"
    }

    override val nombre: String = "Tesseract (offline)"

    private val baseApi = TessBaseAPI()
    private var inicializado = false
    private var idiomaActual: String? = null

    override fun inicializar() {
        // Tesseract se inicializa con el primer idioma necesario al reconocer,
        // no hace falta precargar nada aquí.
        inicializado = true
    }

    /**
     * Copia un archivo .traineddata de assets al almacenamiento interno si aún no existe.
     */
    private fun copiarTrainedData(nombreIdioma: String): String {
        val dirTessdata = File(contexto.filesDir, TESSDATA_DIR_NAME)
        dirTessdata.mkdirs()

        val archivoDestino = File(dirTessdata, "$nombreIdioma.traineddata")
        if (archivoDestino.exists()) {
            return archivoDestino.absolutePath
        }

        val nombreAsset = "$TESSDATA_DIR_NAME/$nombreIdioma.traineddata"
        val metodoOpen = AssetManager::class.java.getDeclaredMethod("open", String::class.java)
        metodoOpen.isAccessible = true
        val entrada: InputStream = metodoOpen.invoke(contexto.assets, nombreAsset) as InputStream
        entrada.use { inStream ->
            val salida: OutputStream = FileOutputStream(archivoDestino)
            salida.use { out ->
                inStream.copyTo(out, 8192)
            }
        }

        Log.d(TAG, "Traineddata copiado: $nombreIdioma (${archivoDestino.length()} bytes)")
        return archivoDestino.absolutePath
    }

    /**
     * Devuelve el código de idioma de Tesseract a partir del código guardado en SharedPreferences.
     * MLKit usa "es"/"en"; Tesseract usa "spa"/"eng".
     */
    private fun codigoIdiomaTesseract(codigoMlkit: String): String {
        return when (codigoMlkit) {
            "en" -> IDIOMA_ENGLISH
            else -> IDIOMA_SPANISH
        }
    }

    override fun reconocer(bitmap: Bitmap): OcrResult {
        if (!inicializado) inicializar()

        // Obtener el idioma guardado en SharedPreferences
        val prefs = contexto.getSharedPreferences("escanercsv_prefs", Context.MODE_PRIVATE)
        val codigoMlkit = prefs.getString("mlkit_language", "es")
        val codigoTess = codigoIdiomaTesseract(codigoMlkit!!)

        // Copiar traineddata si es necesario y inicializar con el idioma correcto.
        // TessBaseAPI.init espera un datapath que contenga la subcarpeta tessdata/,
        // por tanto se pasa filesDir directamente (dentro de él está filesDir/tessdata/).
        copiarTrainedData(codigoTess)
        if (idiomaActual != codigoTess) {
            baseApi.end()
            baseApi.init(contexto.filesDir.absolutePath, codigoTess)
            baseApi.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            idiomaActual = codigoTess
        }

        baseApi.setImage(bitmap)
        val texto = baseApi.getUTF8Text()

        return OcrResult(
            texto = texto,
            bloques = null // Tesseract no proporciona bloques con coordenadas en esta versión
        )
    }

    override fun liberar() {
        baseApi.end()
        inicializado = false
        idiomaActual = null
    }

    override val estaListo: Boolean
        get() = inicializado
}
