package com.MGP.escanercsv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Detecta si una imagen parece una hoja de cálculo (Excel / LibreOffice Calc)
 * haciendo un OCR rápido en una versión reducida del bitmap y buscando letras de
 * columna (A, B, ..., Z, AA, ...) arriba y números de fila (1, 2, 3, ...) a la izquierda.
 *
 * Se debe llamar desde un hilo de fondo (bloquea hasta obtener el resultado o timeout).
 */
object DeteccionHojaCalculo {

    private const val TAMANO_MAX_DETECCION = 2400
    private const val TAG = "DeteccionHojaCalculo"

    /**
     * Devuelve true si la imagen parece una hoja de cálculo.
     */
    fun esHojaDeCalculo(bitmap: Bitmap, contexto: Context): Boolean {
        val bitmapParaDetectar = reducirParaDeteccion(bitmap)
        val latch = CountDownLatch(1)
        var esHoja = false

        Log.d(TAG, "Deteccion inicio: tamanio original ${bitmap.width}x${bitmap.height}, " +
                "para OCR ${bitmapParaDetectar.width}x${bitmapParaDetectar.height}")

        val imagen = InputImage.fromBitmap(bitmapParaDetectar, 0)
        val reconocedor = TextRecognition.getClient(
            TextRecognizerOptions.DEFAULT_OPTIONS
        )

        reconocedor.process(imagen)
            .addOnSuccessListener { texto ->
                esHoja = CsvTableBuilder.detectarHojaCalculo(texto)
                Log.d(TAG, "Deteccion hoja de calculo = $esHoja (${texto.textBlocks.size} bloques OCR)")
                latch.countDown()
            }
            .addOnFailureListener { error ->
                Log.w(TAG, "OCR de deteccion de hoja de calculo fallo", error)
                latch.countDown()
            }

        try {
            val senal = latch.await(8, TimeUnit.SECONDS)
            if (!senal) {
                Log.w(TAG, "Timeout de 8s esperando el OCR de deteccion de hoja de calculo")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }

        bitmapParaDetectar.recycle()
        return esHoja
    }

    private fun reducirParaDeteccion(bitmap: Bitmap): Bitmap {
        val ancho = bitmap.width
        val alto = bitmap.height
        val ladoMax = maxOf(ancho, alto)
        if (ladoMax <= TAMANO_MAX_DETECCION) return bitmap

        val escala = TAMANO_MAX_DETECCION.toFloat() / ladoMax
        val nuevoAncho = (ancho * escala).toInt()
        val nuevoAlto = (alto * escala).toInt()
        return Bitmap.createScaledBitmap(bitmap, nuevoAncho, nuevoAlto, true)
    }
}
