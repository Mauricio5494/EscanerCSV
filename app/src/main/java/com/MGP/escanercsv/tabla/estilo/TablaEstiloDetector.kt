package com.MGP.escanercsv.tabla.estilo

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.Text.Element
import com.google.mlkit.vision.text.Text.Line
import com.google.mlkit.vision.text.Text.TextBlock
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Detecta el estilo visual de una tabla a partir de su bitmap y el resultado de OCR.
 *
 * El algoritmo:
 * 1. Reduce el bitmap para análisis rápido (~1000 px de lado máximo).
 * 2. Agrupa las palabras (Element) de OCR en filas (por Y) y columnas (por X).
 * 3. Muestrea el color de fondo de cada celda (región central, evitando bordes y texto).
 * 4. Aplica k-means (k=3) para identificar encabezado, filas pares e impares.
 * 5. Mide gaps entre columnas/filas y grosor estimado de líneas divisorias.
 *
 * Los valores son una aproximación cercana, no necesariamente idénticos al 100 %.
 */
object TablaEstiloDetector {

    private const val TAMANO_MAX_ANALISIS = 1000
    private const val PASO_MUESTREO = 4
    private const val MARGEN_CELDA_RELATIVO = 0.25f
    private const val TOLERANCIA_AGRUPAMIENTO_Y = 0.35f
    private const val TOLERANCIA_AGRUPAMIENTO_X = 0.35f
    private const val UMBRAL_OSCURO = 90
    private const val ITERACIONES_KMEANS = 20
    private const val K_CLUSTERS = 3

    /**
     * Detecta el estilo de tabla a partir del bitmap y el resultado de OCR.
     */
    fun detectarEstilo(bitmap: Bitmap, resultado: Text?): EstiloTabla {
        val bitmapAnalisis = reducirParaAnalisis(bitmap)

        // 1. Recopilar celdas detectadas por OCR
        val celdas = if (resultado != null) extraerCeldas(resultado) else emptyList()
        if (celdas.isEmpty()) {
            return EstiloTabla(confianza = 0f)
        }

        // 2. Agrupar en filas (Y) y columnas (X)
        val filas = agruparFilas(celdas)
        val columnas = agruparColumnas(celdas)

        // 3. Medir dimensiones promedio
        val altoPromedioFilas = calcularPromedioEspaciado(filas)
        val anchoPromedioColumnas = calcularPromedioEspaciado(columnas)
        val espaciadoVertical = calcularEspaciadoPromedio(filas)
        val espaciadoHorizontal = calcularEspaciadoPromedio(columnas)

        // 4. Detectar colores de fondo por celda
        val coloresFila = muestrarColoresPorFila(bitmapAnalisis, filas, celdas)
        val (colorEncabezado, colorFilaPar, colorFilaImpar) =
            identificarColoresFila(coloresFila)

        // 5. Estimar grosor de líneas divisorias
        val grosorLinea = estimarGrosorLinea(bitmapAnalisis, filas, columnas)

        // 6. Detectar color de fondo de cada columna (filas de datos), excluyendo el encabezado
        val muestrasColumna = muestrarColoresPorColumna(bitmapAnalisis, filas, columnas, celdas)
        val coloresPorColumna = coloresDominantesPorColumna(muestrasColumna, columnas.size)

        // 7. Calcular confianza
        val confianza = calcularConfianza(filas, columnas, colorEncabezado, colorFilaPar, colorFilaImpar)

        bitmapAnalisis.recycle()

        return EstiloTabla(
            colorEncabezado = colorEncabezado,
            colorFilaPar = colorFilaPar,
            colorFilaImpar = colorFilaImpar,
            anchoPromedioColumnas = anchoPromedioColumnas,
            altoPromedioFilas = altoPromedioFilas,
            espaciadoHorizontal = espaciadoHorizontal,
            espaciadoVertical = espaciadoVertical,
            grosorLineaDivisoria = grosorLinea,
            numeroColumnas = columnas.size,
            numeroFilas = filas.size,
            confianza = confianza,
            coloresPorColumna = coloresPorColumna
        )
    }

    /**
     * Reduce el bitmap para que su lado máximo sea TAMANO_MAX_ANALISIS,
     * acelerando el muestreo de píxeles sin perder precisión relevante.
     */
    private fun reducirParaAnalisis(bitmap: Bitmap): Bitmap {
        val ancho = bitmap.width
        val alto = bitmap.height
        val ladoMax = maxOf(ancho, alto)
        if (ladoMax <= TAMANO_MAX_ANALISIS) return bitmap

        val escala = TAMANO_MAX_ANALISIS.toFloat() / ladoMax
        val nuevoAncho = (ancho * escala).toInt()
        val nuevoAlto = (alto * escala).toInt()
        return Bitmap.createScaledBitmap(bitmap, nuevoAncho, nuevoAlto, true)
    }

    /**
     * Extrae las celdas detectadas por OCR como rectángulos con su texto.
     */
    private data class CeldaDetectada(
        val texto: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val centroX: Float,
        val centroY: Float
    )

    private fun extraerCeldas(resultado: Text): List<CeldaDetectada> {
        val celdas = mutableListOf<CeldaDetectada>()
        for (block in resultado.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val box = element.boundingBox
                    if (box != null) {
                        celdas.add(CeldaDetectada(
                            texto = element.text,
                            left = box.left,
                            top = box.top,
                            right = box.right,
                            bottom = box.bottom,
                            centroX = (box.left + box.right) / 2f,
                            centroY = (box.top + box.bottom) / 2f
                        ))
                    }
                }
            }
        }
        return celdas
    }

    /**
     * Agrupa celdas en filas basándose en la coordenada Y de su centro.
     * Dos celdas pertenecen a la misma fila si sus centros Y están cercanos.
     */
    private fun agruparFilas(celdas: List<CeldaDetectada>): List<Band> {
        val ordenadas = celdas.sortedBy { it.centroY }
        val bandas = mutableListOf<Band>()

        for (celda in ordenadas) {
            val bandaExistente = bandas.firstOrNull { b ->
                abs(b.centro - celda.centroY) <= b.altoPromedio * TOLERANCIA_AGRUPAMIENTO_Y
            }
            if (bandaExistente != null) {
                bandaExistente.agregar(celda.centroY)
            } else {
                bandas.add(Band(celda.centroY))
            }
        }
        return bandas.sortedBy { it.centro }
    }

    /**
     * Agrupa celdas en columnas basándose en la coordenada X de su centro.
     */
    private fun agruparColumnas(celdas: List<CeldaDetectada>): List<Band> {
        val ordenadas = celdas.sortedBy { it.centroX }
        val bandas = mutableListOf<Band>()

        for (celda in ordenadas) {
            val bandaExistente = bandas.firstOrNull { b ->
                abs(b.centro - celda.centroX) <= b.anchoPromedio * TOLERANCIA_AGRUPAMIENTO_X
            }
            if (bandaExistente != null) {
                bandaExistente.agregar(celda.centroX)
            } else {
                bandas.add(Band(celda.centroX))
            }
        }
        return bandas.sortedBy { it.centro }
    }

    /**
     * Representa una banda de filas o columnas (agrupación de centros cercanos).
     */
    private class Band(private val primerCentro: Float) {
        private val centros = mutableListOf<Float>(primerCentro)

        val centro: Float
            get() = (centros.sum() / centros.size).toFloat()

        fun agregar(nuevoCentro: Float) {
            centros.add(nuevoCentro)
        }

        val altoPromedio: Float
            get() {
                if (centros.size < 2) return 0f
                val max = centros.maxOrNull() ?: 0f
                val min = centros.minOrNull() ?: 0f
                return (max - min) / (centros.size - 1)
            }

        val anchoPromedio: Float
            get() = altoPromedio
    }

    /**
     * Calcula el espaciado promedio entre bandas consecutivas.
     */
    private fun calcularPromedioEspaciado(bandas: List<Band>): Float {
        if (bandas.size < 2) return 0f
        var suma = 0f
        for (i in 0 until bandas.size - 1) {
            suma += abs(bandas[i + 1].centro - bandas[i].centro)
        }
        return suma / (bandas.size - 1)
    }

    /**
     * Calcula el espacio (gap) promedio entre bandas, restando el tamaño promedio de celda.
     */
    private fun calcularEspaciadoPromedio(bandas: List<Band>): Float {
        if (bandas.size < 2) return 0f
        var suma = 0f
        var count = 0
        for (i in 0 until bandas.size - 1) {
            val gap = abs(bandas[i + 1].centro - bandas[i].centro) - bandas[i].altoPromedio
            if (gap > 0) {
                suma += gap
                count++
            }
        }
        return if (count == 0) 0f else suma / count
    }

    /**
     * Muestra el color de fondo de cada fila, promediando la región central de las celdas
     * de esa fila (evitando bordes y texto).
     */
    private data class MuestraColor(
        val indiceFila: Int,
        val color: Int,
        val peso: Int
    )

    private fun muestrarColoresPorFila(
        bitmap: Bitmap,
        filas: List<Band>,
        celdas: List<CeldaDetectada>
    ): List<MuestraColor> {
        val ancho = bitmap.width
        val alto = bitmap.height
        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        val muestras = mutableListOf<MuestraColor>()
        for ((indiceFila, fila) in filas.withIndex()) {
            val celdasFila = celdas.filter { c ->
                abs(c.centroY - fila.centro) <= fila.altoPromedio * TOLERANCIA_AGRUPAMIENTO_Y
            }
            if (celdasFila.isEmpty()) continue

            var sumaR = 0
            var sumaG = 0
            var sumaB = 0
            var count = 0

            for (celda in celdasFila) {
                val margenX = (celda.right - celda.left) * MARGEN_CELDA_RELATIVO
                val margenY = (celda.bottom - celda.top) * MARGEN_CELDA_RELATIVO
                val xInicial = (celda.left + margenX).coerceIn(0f, (ancho - 1).toFloat()).toInt()
                val xFinal = (celda.right - margenX).coerceAtLeast((xInicial + 1).toFloat()).coerceIn(0f, ancho.toFloat()).toInt()
                val yInicial = (celda.top + margenY).coerceIn(0f, (alto - 1).toFloat()).toInt()
                val yFinal = (celda.bottom - margenY).coerceAtLeast((yInicial + 1).toFloat()).coerceIn(0f, alto.toFloat()).toInt()

                for (y in yInicial until yFinal step PASO_MUESTREO) {
                    for (x in xInicial until xFinal step PASO_MUESTREO) {
                        val idx = y * ancho + x
                        val color = pixeles[idx]
                        val brillo = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3
                        if (brillo > UMBRAL_OSCURO) {
                            sumaR += Color.red(color)
                            sumaG += Color.green(color)
                            sumaB += Color.blue(color)
                            count++
                        }
                    }
                }
            }

            if (count > 0) {
                val colorPromedio = Color.rgb(
                    (sumaR / count).coerceIn(0, 255),
                    (sumaG / count).coerceIn(0, 255),
                    (sumaB / count).coerceIn(0, 255)
                )
                muestras.add(MuestraColor(indiceFila, colorPromedio, count))
            }
        }
        return muestras
    }

    /**
     * Muestra el color de fondo de cada columna, promediando la región central de las celdas
     * de esa columna (evitando bordes y texto). `indiceFila` de MuestraColor se reusa aquí como
     * índice de columna.
     */
    private fun muestrarColoresPorColumna(
        bitmap: Bitmap,
        filas: List<Band>,
        columnas: List<Band>,
        celdas: List<CeldaDetectada>
    ): List<MuestraColor> {
        val ancho = bitmap.width
        val alto = bitmap.height
        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        // La primera fila es el encabezado; sus colores no representan las columnas de datos.
        val yEncabezado = filas.firstOrNull()?.centro ?: -1f

        val muestras = mutableListOf<MuestraColor>()
        for ((indiceColumna, columna) in columnas.withIndex()) {
            val celdasColumna = celdas.filter { c ->
                abs(c.centroX - columna.centro) <= columna.altoPromedio * TOLERANCIA_AGRUPAMIENTO_X &&
                        abs(c.centroY - yEncabezado) > filas.firstOrNull()!!.altoPromedio * TOLERANCIA_AGRUPAMIENTO_Y
            }
            if (celdasColumna.isEmpty()) continue

            var sumaR = 0
            var sumaG = 0
            var sumaB = 0
            var count = 0

            for (celda in celdasColumna) {
                val margenX = (celda.right - celda.left) * MARGEN_CELDA_RELATIVO
                val margenY = (celda.bottom - celda.top) * MARGEN_CELDA_RELATIVO
                val xInicial = (celda.left + margenX).coerceIn(0f, (ancho - 1).toFloat()).toInt()
                val xFinal = (celda.right - margenX).coerceAtLeast((xInicial + 1).toFloat()).coerceIn(0f, ancho.toFloat()).toInt()
                val yInicial = (celda.top + margenY).coerceIn(0f, (alto - 1).toFloat()).toInt()
                val yFinal = (celda.bottom - margenY).coerceAtLeast((yInicial + 1).toFloat()).coerceIn(0f, alto.toFloat()).toInt()

                for (y in yInicial until yFinal step PASO_MUESTREO) {
                    for (x in xInicial until xFinal step PASO_MUESTREO) {
                        val idx = y * ancho + x
                        val color = pixeles[idx]
                        val brillo = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3
                        if (brillo > UMBRAL_OSCURO) {
                            sumaR += Color.red(color)
                            sumaG += Color.green(color)
                            sumaB += Color.blue(color)
                            count++
                        }
                    }
                }
            }

            if (count > 0) {
                val colorPromedio = Color.rgb(
                    (sumaR / count).coerceIn(0, 255),
                    (sumaG / count).coerceIn(0, 255),
                    (sumaB / count).coerceIn(0, 255)
                )
                muestras.add(MuestraColor(indiceColumna, colorPromedio, count))
            }
        }
        return muestras
    }

    /**
     * Devuelve un color de fondo por columna, promediando las muestras de cada una.
     * Las columnas sin muestra se quedan con blanco.
     */
    private fun coloresDominantesPorColumna(
        muestras: List<MuestraColor>,
        numeroColumnas: Int
    ): List<Int> {
        val resultado = mutableListOf<Int>()
        for (j in 0 until numeroColumnas) {
            val delColumna = muestras.filter { it.indiceFila == j }
            val color = if (delColumna.isEmpty()) {
                0xFFFFFFFF.toInt()
            } else {
                var totalPeso = 0
                var sr = 0
                var sg = 0
                var sb = 0
                for (m in delColumna) {
                    sr += Color.red(m.color) * m.peso
                    sg += Color.green(m.color) * m.peso
                    sb += Color.blue(m.color) * m.peso
                    totalPeso += m.peso
                }
                Color.rgb(
                    (sr / totalPeso).coerceIn(0, 255),
                    (sg / totalPeso).coerceIn(0, 255),
                    (sb / totalPeso).coerceIn(0, 255)
                )
            }
            resultado.add(color)
        }
        return resultado
    }

    /**
     * Identifica los colores de encabezado, filas pares e impares a partir de las muestras.
     * Usa k-means simplificado (k=3) sobre los colores más frecuentes.
     */
    private fun identificarColoresFila(muestras: List<MuestraColor>): Triple<Int, Int, Int> {
        if (muestras.isEmpty()) {
            return Triple(0xFF4CAF50.toInt(), 0xFFFFFFFF.toInt(), 0xFFF5F5F5.toInt())
        }

        if (muestras.size == 1) {
            val c = muestras.first().color
            return Triple(c, c, c)
        }

        val semillas = muestras.take(K_CLUSTERS).map { it.color }
        val clusters = mutableListOf<Cluster>()
        for (s in semillas) clusters.add(Cluster(s))

        for (iter in 0 until ITERACIONES_KMEANS) {
            for (cluster in clusters) cluster.asignados.clear()
            for (muestra in muestras) {
                val mejor = clusters.minByOrNull { distanciaColor(it.centro, muestra.color) }!!
                mejor.asignados.add(muestra)
            }

            var cambio = false
            for (cluster in clusters) {
                if (cluster.asignados.isEmpty()) continue
                val nuevoR = cluster.asignados.map { Color.red(it.color) }.average().toInt()
                val nuevoG = cluster.asignados.map { Color.green(it.color) }.average().toInt()
                val nuevoB = cluster.asignados.map { Color.blue(it.color) }.average().toInt()
                val nuevoCentro = Color.rgb(nuevoR, nuevoG, nuevoB)
                if (nuevoCentro != cluster.centro) {
                    cluster.centro = nuevoCentro
                    cambio = true
                }
            }
            if (!cambio) break
        }

        clusters.sortByDescending { it.asignados.size }

        val colorEncabezado = muestras.firstOrNull { it.indiceFila == 0 }?.color
            ?: clusters.firstOrNull()?.centro ?: 0xFF4CAF50.toInt()

        val colorFilaPar = if (clusters.size >= 2) clusters[1].centro else colorEncabezado
        val colorFilaImpar = if (clusters.size >= 3) clusters[2].centro else colorFilaPar

        return Triple(colorEncabezado, colorFilaPar, colorFilaImpar)
    }

    private class Cluster(var centro: Int = 0) {
        val asignados = mutableListOf<MuestraColor>()
    }

    private fun distanciaColor(c1: Int, c2: Int): Float {
        val dr = Color.red(c1) - Color.red(c2)
        val dg = Color.green(c1) - Color.green(c2)
        val db = Color.blue(c1) - Color.blue(c2)
        return sqrt((dr * dr + dg * dg + db * db).toDouble()).toFloat()
    }

    /**
     * Estima el grosor de las líneas divisorias analizando perfiles de proyección
     * en los gaps entre columnas y filas.
     */
    private fun estimarGrosorLinea(
        bitmap: Bitmap,
        filas: List<Band>,
        columnas: List<Band>
    ): Float {
        val ancho = bitmap.width
        val alto = bitmap.height
        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        val grosores = mutableListOf<Float>()

        for (i in 0 until columnas.size - 1) {
            val xMedio = ((columnas[i].centro + columnas[i + 1].centro) / 2).toInt()
            if (xMedio in 0 until ancho) {
                val grosor = medirGrosorLineaVertical(pixeles, ancho, alto, xMedio)
                if (grosor > 0) grosores.add(grosor)
            }
        }

        for (i in 0 until filas.size - 1) {
            val yMedio = ((filas[i].centro + filas[i + 1].centro) / 2).toInt()
            if (yMedio in 0 until alto) {
                val grosor = medirGrosorLineaHorizontal(pixeles, ancho, alto, yMedio)
                if (grosor > 0) grosores.add(grosor)
            }
        }

        return if (grosores.isEmpty()) 0f else grosores.sorted()[grosores.size / 2]
    }

    private fun medirGrosorLineaVertical(
        pixeles: IntArray, ancho: Int, alto: Int, x: Int
    ): Float {
        var enLinea = false
        var largoActual = 0
        val largos = mutableListOf<Int>()

        for (y in 0 until alto) {
            val idx = y * ancho + x
            val color = pixeles[idx]
            val brillo = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3
            if (brillo < UMBRAL_OSCURO) {
                if (!enLinea) {
                    enLinea = true
                    largoActual = 1
                } else {
                    largoActual++
                }
            } else {
                if (enLinea && largoActual > 0) {
                    largos.add(largoActual)
                    largoActual = 0
                    enLinea = false
                }
            }
        }
        if (enLinea && largoActual > 0) largos.add(largoActual)

        return if (largos.isEmpty()) 0f else largos.sum().toFloat() / largos.size
    }

    private fun medirGrosorLineaHorizontal(
        pixeles: IntArray, ancho: Int, alto: Int, y: Int
    ): Float {
        var enLinea = false
        var largoActual = 0
        val largos = mutableListOf<Int>()

        for (x in 0 until ancho) {
            val idx = y * ancho + x
            val color = pixeles[idx]
            val brillo = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3
            if (brillo < UMBRAL_OSCURO) {
                if (!enLinea) {
                    enLinea = true
                    largoActual = 1
                } else {
                    largoActual++
                }
            } else {
                if (enLinea && largoActual > 0) {
                    largos.add(largoActual)
                    largoActual = 0
                    enLinea = false
                }
            }
        }
        if (enLinea && largoActual > 0) largos.add(largoActual)

        return if (largos.isEmpty()) 0f else largos.sum().toFloat() / largos.size
    }

    /**
     * Calcula un nivel de confianza (0.0 a 1.0) basado en la cantidad de celdas detectadas
     * y la diferenciación entre los colores de encabezado y filas.
     */
    private fun calcularConfianza(
        filas: List<Band>,
        columnas: List<Band>,
        colorEncabezado: Int,
        colorFilaPar: Int,
        colorFilaImpar: Int
    ): Float {
        var confianza = 0.3f

        confianza += minOf(filas.size * 0.05f, 0.3f)
        confianza += minOf(columnas.size * 0.02f, 0.2f)

        val difEncabezadoPar = distanciaColor(colorEncabezado, colorFilaPar)
        val difParImpar = distanciaColor(colorFilaPar, colorFilaImpar)
        val difTotal = (difEncabezadoPar + difParImpar) / 2f
        confianza += minOf(difTotal / 400f, 0.2f)

        return minOf(confianza, 1.0f)
    }
}
