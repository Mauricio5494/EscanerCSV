package com.MGP.escanercsv.cloud

/**
 * Una celda detectada por Google Document AI (o por el backend intermedio).
 *
 * fila y columna son el índice en la tabla detectada (0 = primera fila/columna).
 * x, y, ancho y alto son coordenadas normalizadas (0.0 a 1.0) sobre la imagen.
 * confianza es la puntuación de confianza del reconocedor (0.0 a 1.0).
 * pagina es el número de pagina del documento (1-indexed).
 */
data class CloudCell(
    val fila: Int,
    val columna: Int,
    val texto: String,
    val x: Float,
    val y: Float,
    val ancho: Float,
    val alto: Float,
    val confianza: Float,
    val pagina: Int = 1
)
