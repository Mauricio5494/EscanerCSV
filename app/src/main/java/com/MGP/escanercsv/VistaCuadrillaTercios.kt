package com.MGP.escanercsv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Vista que dibuja la regla de tercios (cuadrícula 3x3) sobre la imagen.
 */
class VistaCuadrillaTercios @JvmOverloads constructor(
    contexto: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(contexto, attrs, defStyleAttr) {

    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(contexto, R.color.crop_frame)
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(lienzo: Canvas) {
        super.onDraw(lienzo)
        val ancho = width.toFloat()
        val alto = height.toFloat()
        if (ancho == 0f || alto == 0f) return

        // Líneas verticales (tercios)
        lienzo.drawLine(ancho / 3f, 0f, ancho / 3f, alto, pintura)
        lienzo.drawLine(2f * ancho / 3f, 0f, 2f * ancho / 3f, alto, pintura)

        // Líneas horizontales (tercios)
        lienzo.drawLine(0f, alto / 3f, ancho, alto / 3f, pintura)
        lienzo.drawLine(0f, 2f * alto / 3f, ancho, 2f * alto / 3f, pintura)
    }
}
