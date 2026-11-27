package com.MGP.escanercsv

import android.content.Context
import android.graphics.Matrix
import android.util.AttributeSet
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView

/**
 * ImageView con soporte para transformación por matriz (escala + pan).
 * Permite aplicar zoom y desplazamiento sobre la imagen mostrada.
 */
class VistaImagenConZoom @JvmOverloads constructor(
    contexto: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : AppCompatImageView(contexto, attrs, defStyleAttr) {

    private val matriz = Matrix()

    fun aplicarTransformacion(escala: Float, panX: Float, panY: Float) {
        matriz.reset()
        matriz.postScale(escala, escala)
        matriz.postTranslate(panX, panY)
        setImageMatrix(matriz)
    }
}
