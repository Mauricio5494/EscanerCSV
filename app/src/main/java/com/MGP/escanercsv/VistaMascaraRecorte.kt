package com.MGP.escanercsv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Vista personalizada que dibuja un fondo semitransparente con un agujero en forma de
 * cuadrilátero definido por 4 esquinas (orden: SI, SD, ID, II).
 */
class VistaMascaraRecorte @JvmOverloads constructor(
    contexto: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(contexto, attrs, defStyleAttr) {

    private val caminoRecorte = Path()
    private val caminoDiferencia = Path()
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(contexto, R.color.crop_mask)
        style = Paint.Style.FILL
    }

    init {
        setWillNotDraw(false)
    }

    fun definirEsquinas(esquinas: Array<PointF>) {
        caminoRecorte.reset()
        caminoRecorte.moveTo(esquinas[0].x, esquinas[0].y)
        caminoRecorte.lineTo(esquinas[1].x, esquinas[1].y)
        caminoRecorte.lineTo(esquinas[2].x, esquinas[2].y)
        caminoRecorte.lineTo(esquinas[3].x, esquinas[3].y)
        caminoRecorte.close()
        invalidate()
    }

    override fun onDraw(lienzo: Canvas) {
        super.onDraw(lienzo)
        val ancho = width.toFloat()
        val alto = height.toFloat()

        lienzo.save()
        caminoDiferencia.reset()
        caminoDiferencia.addRect(0f, 0f, ancho, alto, Path.Direction.CW)
        caminoDiferencia.op(caminoRecorte, Path.Op.DIFFERENCE)
        lienzo.clipPath(caminoDiferencia)
        lienzo.drawPaint(pintura)
        lienzo.restore()
    }
}
