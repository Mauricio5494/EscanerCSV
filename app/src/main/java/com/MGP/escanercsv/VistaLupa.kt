package com.MGP.escanercsv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Vista personalizada que funciona como lupa (magnifier).
 */
class VistaLupa @JvmOverloads constructor(
    contexto: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(contexto, attrs, defStyleAttr) {

    private var bitmap: Bitmap? = null
    private var centroImagenX = 0f
    private var centroImagenY = 0f
    private var anchoLupa = 0f
    private var altoLupa = 0f
    private val radioRegion = 60f
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bordePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val cruzPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 16f
        xfermode = PorterDuffXfermode(PorterDuff.Mode.XOR)
    }

    init {
        setWillNotDraw(false)
    }

    fun setBitmap(bmp: Bitmap?) {
        bitmap = bmp
        invalidate()
    }

    fun setCentroImagen(x: Float, y: Float) {
        centroImagenX = x
        centroImagenY = y
        invalidate()
    }

    fun setTamano(ancho: Float, alto: Float) {
        anchoLupa = ancho
        altoLupa = alto
    }

    override fun onDraw(lienzo: Canvas) {
        super.onDraw(lienzo)
        if (bitmap == null || anchoLupa == 0f || altoLupa == 0f) return

        val cx = anchoLupa / 2f
        val cy = altoLupa / 2f
        val radioExterior = min(anchoLupa, altoLupa) / 2f
        val radioInterior = radioExterior - bordePaint.strokeWidth / 2f

        lienzo.drawCircle(cx, cy, radioExterior, bordePaint)

        lienzo.save()
        val caminoCircular = Path()
        caminoCircular.addCircle(cx, cy, radioInterior, Path.Direction.CW)
        lienzo.clipPath(caminoCircular)

        val bmpW = bitmap!!.width.toFloat()
        val bmpH = bitmap!!.height.toFloat()

        val srcLeft = centroImagenX - radioRegion
        val srcTop = centroImagenY - radioRegion
        val srcRight = centroImagenX + radioRegion
        val srcBottom = centroImagenY + radioRegion

        val srcW = srcRight - srcLeft
        val srcH = srcBottom - srcTop

        var clampedLeft = srcLeft.coerceIn(0f, bmpW - srcW.coerceAtLeast(0f))
        var clampedTop = srcTop.coerceIn(0f, bmpH - srcH.coerceAtLeast(0f))
        if (clampedLeft + srcW > bmpW) clampedLeft = bmpW - srcW
        if (clampedTop + srcH > bmpH) clampedTop = bmpH - srcH
        clampedLeft = clampedLeft.coerceAtLeast(0f)
        clampedTop = clampedTop.coerceAtLeast(0f)

        val srcRect = Rect(
            clampedLeft.toInt(),
            clampedTop.toInt(),
            (clampedLeft + srcW).toInt(),
            (clampedTop + srcH).toInt()
        )

        val margen = bordePaint.strokeWidth / 2f
        val dstRect = RectF(margen, margen, anchoLupa - margen, altoLupa - margen)

        val dstW = dstRect.width()
        val dstH = dstRect.height()
        val scale = min(dstW / srcW, dstH / srcH)
        val scaledW = srcW * scale
        val scaledH = srcH * scale
        val offsetX = (dstW - scaledW) / 2f
        val offsetY = (dstH - scaledH) / 2f

        val dstFinal = RectF(
            dstRect.left + offsetX,
            dstRect.top + offsetY,
            dstRect.left + offsetX + scaledW,
            dstRect.top + offsetY + scaledH
        )

        lienzo.drawBitmap(bitmap!!, srcRect, dstFinal, pintura)

        lienzo.drawLine(cx - 48f, cy, cx + 48f, cy, cruzPaint)
        lienzo.drawLine(cx, cy - 48f, cx, cy + 48f, cruzPaint)

        lienzo.restore()
    }
}
