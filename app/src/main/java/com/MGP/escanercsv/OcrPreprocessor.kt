package com.MGP.escanercsv

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Preprocesa una imagen para mejorar la calidad del OCR.
 *
 * Aplica umbral de Otsu para binarizar la imagen (blanco y negro),
 * lo que aumenta el contraste entre el texto y el fondo y ayuda a
 * ML Kit a reconocer el texto con mayor precisión, especialmente
 * en fotos con sombras, baja resolución o iluminación desigual.
 *
 * La imagen original no se modifica; se devuelve un nuevo Bitmap.
 */
object OcrPreprocessor {

    /**
     * Devuelve una versión binarizada (blanco y negro) del bitmap recibido,
     * optimizada para el reconocimiento de texto.
     */
    fun preprocesarParaOcr(bitmap: Bitmap): Bitmap {
        val ancho = bitmap.width
        val alto = bitmap.height
        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        // Convertir a escala de grises y construir histograma
        val grises = IntArray(pixeles.size)
        val histograma = IntArray(256)

        for (i in pixeles.indices) {
            val color = pixeles[i]
            val gris = ((Color.red(color) + Color.green(color) + Color.blue(color)) / 3).coerceIn(0, 255)
            grises[i] = gris
            histograma[gris]++
        }

        // Calcular umbral óptimo con el método de Otsu
        val umbral = calcularUmbralOtsu(histograma, pixeles.size)

        // Binarizar: píxeles por encima del umbral -> blanco, resto -> negro
        for (i in grises.indices) {
            val gris = if (grises[i] > umbral) 255 else 0
            pixeles[i] = Color.argb(Color.alpha(pixeles[i]), gris, gris, gris)
        }

        val resultado = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        resultado.setPixels(pixeles, 0, ancho, 0, 0, ancho, alto)
        return resultado
    }

    /**
     * Calcula el umbral óptimo usando el método de Otsu (varianza entre clases máxima).
     */
    private fun calcularUmbralOtsu(histograma: IntArray, total: Int): Int {
        var sumaTotal = 0
        for (i in 0 until 256) {
            sumaTotal += i * histograma[i]
        }

        var sumaFondo = 0
        var pesoFondo = 0
        var pesoPrimero = 0
        var mediaFondo = 0
        var mediaPrimero = 0
        var maxVarianza = 0.0
        var umbral = 0

        for (i in 0 until 256) {
            pesoFondo += histograma[i]
            if (pesoFondo == 0) continue
            pesoPrimero = total - pesoFondo
            if (pesoPrimero == 0) break

            sumaFondo += i * histograma[i]
            mediaFondo = sumaFondo / pesoFondo
            mediaPrimero = (sumaTotal - sumaFondo) / pesoPrimero

            val varianzaEntreClases = pesoFondo.toDouble() * pesoPrimero * Math.pow((mediaFondo - mediaPrimero).toDouble(), 2.0)
            if (varianzaEntreClases > maxVarianza) {
                maxVarianza = varianzaEntreClases
                umbral = i
            }
        }

        return umbral
    }
}
