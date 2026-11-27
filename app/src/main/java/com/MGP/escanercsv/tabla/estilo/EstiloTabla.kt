package com.MGP.escanercsv.tabla.estilo

/**
 * Estilo detectado de una tabla a partir de su imagen.
 * Los valores no tienen por qué ser idénticos al 100 % al original;
 * son una aproximación cercana para replicar el aspecto visual.
 *
 * @param colorEncabezado Color de fondo del encabezado (ARGB)
 * @param colorFilaPar Color de fondo de filas pares (ARGB)
 * @param colorFilaImpar Color de fondo de filas impares (ARGB)
 * @param anchoPromedioColumnas Ancho promedio de las columnas en píxeles de imagen
 * @param altoPromedioFilas Alto promedio de las filas en píxeles de imagen
 * @param espaciadoHorizontal Espaciado entre columnas en píxeles
 * @param espaciadoVertical Espaciado entre filas en píxeles
 * @param grosorLineaDivisoria Grosor estimado de las líneas divisorias en píxeles
 * @param numeroColumnas Número de columnas detectadas
 * @param numeroFilas Número de filas detectadas
 * @param confianza Nivel de confianza de la detección (0.0 a 1.0)
 */
data class EstiloTabla(
    val colorEncabezado: Int = 0xFF4CAF50.toInt(),
    val colorFilaPar: Int = 0xFFFFFFFF.toInt(),
    val colorFilaImpar: Int = 0xFFF5F5F5.toInt(),
    val anchoPromedioColumnas: Float = 0f,
    val altoPromedioFilas: Float = 0f,
    val espaciadoHorizontal: Float = 0f,
    val espaciadoVertical: Float = 0f,
    val grosorLineaDivisoria: Float = 0f,
    val numeroColumnas: Int = 0,
    val numeroFilas: Int = 0,
    val confianza: Float = 0f,

    // Color de fondo detectado de cada columna (filas de datos), índice 0 = primera columna.
    // Cuando está vacío se usa el fallback de filas pares/impares.
    val coloresPorColumna: List<Int> = emptyList()
)
