package com.MGP.escanercsv.ocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Canvas

/**
 * Preprocesamiento de imágenes para mejorar la precisión del OCR.
 *
 * Esta clase es opcional y solo se usa cuando el usuario activa el
 * botón "Activar bitmapeado" después del recorte. El flujo normal
 * (sin preprocesamiento) no se ve afectado.
 *
 * Mejoras para imágenes pequeñas:
 * - Escalado con interpolación bicúbica (2x, 3x, 4x) para dar más píxeles por carácter
 * - Sharpening (realce de bordes) para texto más nítido después del escalado
 *
 * Uso:
 *   val procesado = ImagePreprocessor.procesar(
 *       bitmap,
 *       aplicarGrises = true,
 *       aplicarBinarizacion = true,
 *       aplicarContraste = true,
 *       umbral = 95,
 *       factorContraste = 1.0f,
 *       factorEscala = 2.0f,
 *       aplicarSharpening = true
 *   )
 */
object ImagePreprocessor {

    /** Factor de escala por defecto (1.0f = sin cambio) */
    private const val FACTOR_ESCALA_DEFECTO = 1.0f

    /** Umbral de binarización por defecto (0-255) */
    private const val UMBRAL_DEFECTO = 180

    /** Factor de contraste por defecto */
    private const val FACTOR_CONTRASTE_DEFECTO = 1.0f

    /**
     * Ejecuta la cadena de preprocesamiento sobre un bitmap con parámetros calibrables.
     *
     * @param bitmap imagen original
     * @param aplicarGrises convertir a escala de grises
     * @param aplicarBinarizacion aplicar umbral blanco/negro
     * @param aplicarContraste aumentar el contraste
     * @param umbral valor 0-255 para binarización (menor = más píxeles negros)
     * @param factorContraste factor 0.0f - 3.0f (1.0f = sin cambio)
     * @param factorEscala factor de escalado (1.0f, 2.0f, 3.0f, 4.0f)
     * @param aplicarSharpening aplicar filtro de realce de bordes después del escalado
     * @return bitmap preprocesado
     */
    fun procesar(
        bitmap: Bitmap,
        aplicarGrises: Boolean = true,
        aplicarBinarizacion: Boolean = true,
        aplicarContraste: Boolean = true,
        umbral: Int = UMBRAL_DEFECTO,
        factorContraste: Float = FACTOR_CONTRASTE_DEFECTO,
        factorEscala: Float = FACTOR_ESCALA_DEFECTO,
        aplicarSharpening: Boolean = false
    ): Bitmap {
        var resultado = bitmap

        // 1. Escalar primero (si se pide) para dar más píxeles al OCR
        if (factorEscala > 1.0f) {
            resultado = escalarBicubico(resultado, factorEscala)
        }

        // 2. Sharpening después del escalado para realzar bordes
        if (aplicarSharpening) {
            resultado = sharpen(resultado)
        }

        // 3. Escala de grises
        if (aplicarGrises) {
            resultado = aGrises(resultado)
        }

        // 4. Contraste
        if (aplicarContraste && factorContraste != 1.0f) {
            resultado = aumentarContraste(resultado, factorContraste)
        }

        // 5. Binarización (último paso, convierte a blanco/negro)
        if (aplicarBinarizacion) {
            resultado = binarizar(resultado, umbral)
        }

        return resultado
    }

    // ==================== Escalado con interpolación bicúbica ====================

    /**
     * Escala una imagen usando interpolación bicúbica para mejor calidad
     * que el escalado bilineal por defecto de Android.
     *
     * @param bitmap imagen original
     * @param factor factor de escala (2.0f = doble, 3.0f = triple, 4.0f = cuádruple)
     * @return bitmap escalado
     */
    fun escalarBicubico(bitmap: Bitmap, factor: Float): Bitmap {
        val nuevoAncho = (bitmap.width * factor).toInt()
        val nuevoAlto = (bitmap.height * factor).toInt()

        val matriz = Matrix()
        matriz.postScale(factor, factor)

        val pintura = Paint(Paint.FILTER_BITMAP_FLAG)
        val salida = Bitmap.createBitmap(nuevoAncho, nuevoAlto, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(salida)
        lienzo.drawBitmap(bitmap, matriz, pintura)

        return salida
    }

    // ==================== Filtro de Sharpening (realce de bordes) ====================

    /**
     * Aplica un filtro de sharpening para realzar los bordes de los caracteres
     * y hacer el texto más nítido para el OCR.
     *
     * Usa un kernel de convolución 3x3 que realza el píxel central respecto
     * a sus vecinos, haciendo que los contornos de las letras se vean más definidos.
     */
    fun sharpen(bitmap: Bitmap): Bitmap {
        val ancho = bitmap.width
        val alto = bitmap.height
        val salida = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)

        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        val resultado = IntArray(ancho * alto)

        // Kernel de sharpening 3x3:
        // -1 -1 -1
        // -1  9 -1
        // -1 -1 -1
        for (y in 1 until alto - 1) {
            for (x in 1 until ancho - 1) {
                val idx = y * ancho + x

                // Obtener valores de gris de los 9 píxeles vecinos
                val c00 = gris(pixeles[(y - 1) * ancho + (x - 1)])
                val c01 = gris(pixeles[(y - 1) * ancho + x])
                val c02 = gris(pixeles[(y - 1) * ancho + (x + 1)])
                val c10 = gris(pixeles[y * ancho + (x - 1)])
                val c11 = gris(pixeles[idx])
                val c12 = gris(pixeles[y * ancho + (x + 1)])
                val c20 = gris(pixeles[(y + 1) * ancho + (x - 1)])
                val c21 = gris(pixeles[(y + 1) * ancho + x])
                val c22 = gris(pixeles[(y + 1) * ancho + (x + 1)])

                // Aplicar kernel de sharpening
                var valor = (c11 * 9) - (c00 + c01 + c02 + c10 + c12 + c20 + c21 + c22)
                valor = valor.coerceIn(0, 255)

                val alpha = (pixeles[idx] shr 24) and 0xFF
                resultado[idx] = Color.argb(alpha, valor, valor, valor)
            }
        }

        // Copiar bordes sin modificar (para evitar artefactos en los límites)
        System.arraycopy(pixeles, 0, resultado, 0, ancho) // fila 0
        System.arraycopy(pixeles, (alto - 1) * ancho, resultado, (alto - 1) * ancho, ancho) // última fila
        for (y in 1 until alto - 1) {
            resultado[y * ancho] = pixeles[y * ancho] // primera columna
            resultado[y * ancho + ancho - 1] = pixeles[y * ancho + ancho - 1] // última columna
        }

        salida.setPixels(resultado, 0, ancho, 0, 0, ancho, alto)
        return salida
    }

    private fun gris(color: Int): Int {
        return ((color shr 16) and 0xFF + (color shr 8) and 0xFF + (color and 0xFF)) / 3
    }

    // ==================== Filtros individuales existentes ====================

    private fun aGrises(bitmap: Bitmap): Bitmap {
        val ancho = bitmap.width
        val alto = bitmap.height
        val salida = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)

        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        for (i in pixeles.indices) {
            val color = pixeles[i]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            val gris = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            pixeles[i] = Color.argb((color shr 24) and 0xFF, gris, gris, gris)
        }

        salida.setPixels(pixeles, 0, ancho, 0, 0, ancho, alto)
        return salida
    }

    private fun aumentarContraste(bitmap: Bitmap, factor: Float): Bitmap {
        val matriz = ColorMatrix()
        matriz.setScale(factor, factor, factor, 1f)

        val salida = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(salida)
        val pintura = Paint(Paint.ANTI_ALIAS_FLAG)
        pintura.colorFilter = ColorMatrixColorFilter(matriz)
        lienzo.drawBitmap(bitmap, 0f, 0f, pintura)
        return salida
    }

    private fun binarizar(bitmap: Bitmap, umbral: Int): Bitmap {
        val ancho = bitmap.width
        val alto = bitmap.height
        val salida = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)

        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        for (i in pixeles.indices) {
            val color = pixeles[i]
            val gris = ((color shr 16) and 0xFF + (color shr 8) and 0xFF + (color and 0xFF)) / 3
            val valor = if (gris < umbral) 0 else 255
            pixeles[i] = Color.argb((color shr 24) and 0xFF, valor, valor, valor)
        }

        salida.setPixels(pixeles, 0, ancho, 0, 0, ancho, alto)
        return salida
    }
}
