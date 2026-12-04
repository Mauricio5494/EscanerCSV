package com.MGP.escanercsv.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.Text.TextBlock
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.TextRecognition

/**
 * Implementación de OcrEngine usando Google ML Kit Text Recognition (v2).
 *
 * El reconocedor latino es multiidioma por defecto (español e inglés incluidos)
 * y no permite forzar un idioma específico mediante API pública en esta versión,
 * por tanto se usa TextRecognizerOptions.DEFAULT_OPTIONS.
 */
class OcrMlkit(private val contexto: Context) : OcrEngine {

    override val nombre: String = "ML Kit (Google)"

    private var reconocedor: com.google.mlkit.vision.text.TextRecognizer? = null
    private var inicializado = false
    private var ultimoTextoReconocido: com.google.mlkit.vision.text.Text? = null

    override fun inicializar() {
        if (inicializado) return
        reconocedor = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        inicializado = true
    }

    override fun reconocer(bitmap: Bitmap): OcrResult {
        if (!inicializado) inicializar()
        val reconocedor = reconocedor ?: throw IllegalStateException("Reconocedor MLKit no inicializado")

        val imagen = InputImage.fromBitmap(bitmap, 0)
        val task = reconocedor.process(imagen)
        return try {
            val resultado: Text = Tasks.await(task)
            ultimoTextoReconocido = resultado

            val bloques = resultado.textBlocks.mapNotNull { bloque: TextBlock ->
                val box: Rect? = bloque.boundingBox
                if (box == null) return@mapNotNull null
                OcrBloque(
                    texto = bloque.text,
                    izquierda = box.left,
                    superior = box.top,
                    derecha = box.right,
                    inferior = box.bottom
                )
            }

            OcrResult(
                texto = resultado.text,
                bloques = bloques
            )
        } catch (e: Exception) {
            // ML Kit puede fallar si el pipeline de VisionKit devuelve resultado vacío
            // (por ejemplo, con imágenes preprocesadas demasiado agresivas).
            // Devolvemos un resultado vacío en lugar de crashear.
            ultimoTextoReconocido = null
            OcrResult(texto = "", bloques = emptyList())
        }
    }

    override fun liberar() {
        reconocedor?.close()
        reconocedor = null
        inicializado = false
    }

    override val estaListo: Boolean
        get() = inicializado

    override fun obtenerTextoRaw(): Any? = ultimoTextoReconocido
}
