package com.MGP.escanercsv.tabla

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.Text.Element
import com.google.mlkit.vision.text.Text.Line
import com.google.mlkit.vision.text.Text.TextBlock

/**
 * Detector de tablas basado en líneas.
 *
 * Esta clase analiza una imagen de una tabla detectando las líneas horizontales
 * y verticales que forman los bordes de las celdas, y luego asigna cada palabra
 * del OCR a su celda correspondiente.
 *
 * Uso:
 *   val detector = TablaDetectorLineas.create(bitmap)
 *   val estructura = detector.detectarTabla(textoOCR)
 *   // estructura.filas -> List<List<CeldaExcel>> (todas las filas tienen el mismo largo)
 */
class TablaDetectorLineas(private val bitmap: Bitmap) {

    companion object {
        /** Umbral para considerar que un píxel es parte de una línea (umbral de oscuridad) */
        private const val UMBRAL_LINEA = 100

        /** Fracción mínima de la anchura/ancho para considerar una línea válida */
        private const val FRACCION_MIN_LINEA = 0.3f

        /** Umbral para agrupar líneas cercanas (en píxeles) */
        private const val UMBRAL_AGRUPAR_LINEAS = 3

        /** Número mínimo de líneas horizontales para considerar que hay una tabla */
        private const val MIN_LINEAS_HORIZONTALES = 2

        /** Número mínimo de líneas verticales para considerar que hay una tabla */
        private const val MIN_LINEAS_VERTICALES = 2

        @JvmStatic
        fun create(bitmap: Bitmap): TablaDetectorLineas {
            return TablaDetectorLineas(bitmap)
        }
    }

    /** Resultado de la construcción de la estructura de tabla. */
    data class TableStructure(
        val filas: List<List<CeldaExcel>>,
        val coordenadas: CoordenadasExcel
    )

    /** Una celda de la tabla con sus coordenadas de Excel (si se detectaron). */
    data class CeldaExcel(
        val texto: String,
        val columnaExcel: Int? = null,
        val filaExcel: Int? = null
    )

    /** Coordenadas de Excel detectadas en la tabla. */
    data class CoordenadasExcel(
        val letrasColumna: Map<Int, String> = emptyMap(),
        val numerosFila: Map<Int, Int> = emptyMap()
    )

    /** Información de una línea detectada en la imagen. */
    private data class Linea(
        val coordenada: Int,
        val espesor: Int,
        val longitud: Int
    )

    /** Ancho del bitmap */
    private val ancho = bitmap.width

    /** Alto del bitmap */
    private val alto = bitmap.height

    /** Matriz de píxeles en escala de grises */
    private val pixelesGrises = IntArray(ancho * alto)

    /** Líneas horizontales detectadas */
    private val lineasHorizontales = mutableListOf<Linea>()

    /** Líneas verticales detectadas */
    private val lineasVerticales = mutableListOf<Linea>()

    init {
        cargarBitmapAGrises()
    }

    /** Carga el bitmap en escala de grises en pixelesGrises */
    private fun cargarBitmapAGrises() {
        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)

        for (i in pixeles.indices) {
            val color = pixeles[i]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = (color and 0xFF)
            val gris = ((r + g + b) / 3)
            pixelesGrises[i] = gris
        }
    }

    /**
     * Detecta si la imagen contiene una tabla basada en líneas.
     * Retorna true si se detectan suficientes líneas horizontales y verticales.
     */
    fun esTabla(): Boolean {
        detectarLineasHorizontales()
        detectarLineasVerticales()
        return lineasHorizontales.size >= MIN_LINEAS_HORIZONTALES &&
                lineasVerticales.size >= MIN_LINEAS_VERTICALES
    }

    /**
     * Detecta líneas horizontales buscando filas con muchos píxeles oscuros.
     */
    private fun detectarLineasHorizontales() {
        lineasHorizontales.clear()
        val anchoPixeles = ancho

        for (y in 0 until alto) {
            var oscuros = 0
            for (x in 0 until anchoPixeles) {
                if (pixelesGrises[y * ancho + x] < UMBRAL_LINEA) {
                    oscuros++
                }
            }

            if (oscuros >= anchoPixeles * FRACCION_MIN_LINEA) {
                lineasHorizontales.add(Linea(y, oscuros, oscuros))
            }
        }

        agruparLineas(lineasHorizontales)
    }

    /**
     * Detecta líneas verticales buscando columnas con muchos píxeles oscuros.
     */
    private fun detectarLineasVerticales() {
        lineasVerticales.clear()
        val altoPixeles = alto

        for (x in 0 until ancho) {
            var oscuros = 0
            for (y in 0 until altoPixeles) {
                if (pixelesGrises[y * ancho + x] < UMBRAL_LINEA) {
                    oscuros++
                }
            }

            if (oscuros >= altoPixeles * FRACCION_MIN_LINEA) {
                lineasVerticales.add(Linea(x, oscuros, oscuros))
            }
        }

        agruparLineas(lineasVerticales)
    }

    /**
     * Agrupa líneas cercanas para evitar duplicados.
     */
    private fun agruparLineas(lineas: MutableList<Linea>) {
        if (lineas.isEmpty()) return

        val agrupadas = mutableListOf<Linea>()
        var actual = lineas[0]

        for (i in 1 until lineas.size) {
            val siguiente = lineas[i]
            if (siguiente.coordenada - actual.coordenada <= UMBRAL_AGRUPAR_LINEAS) {
                val nuevoCoordenada = (actual.coordenada + siguiente.coordenada) / 2
                val nuevoEspesor = (actual.espesor + siguiente.espesor) / 2
                val nuevoLongitud = maxOf(actual.longitud, siguiente.longitud)
                actual = Linea(nuevoCoordenada, nuevoEspesor, nuevoLongitud)
            } else {
                agrupadas.add(actual)
                actual = siguiente
            }
        }
        agrupadas.add(actual)

        lineas.clear()
        lineas.addAll(agrupadas)
    }

    /**
     * Detecta la tabla en el resultado de OCR y devuelve la estructura.
     *
     * @param textoOcr resultado del OCR de ML Kit
     * @return TableStructure con las filas de celdas y coordenadas de Excel
     */
    fun detectarTabla(textoOcr: Text): TableStructure {
        detectarLineasHorizontales()
        detectarLineasVerticales()

        if (lineasHorizontales.size < 2 || lineasVerticales.size < 2) {
            return TableStructure(
                filas = emptyList(),
                coordenadas = CoordenadasExcel()
            )
        }

        val lineasHoriz = lineasHorizontales.sortedBy { it.coordenada }
        val lineasVert = lineasVerticales.sortedBy { it.coordenada }

        val numColumnas = lineasVert.size - 1
        val numFilas = lineasHoriz.size - 1

        val filas = mutableListOf<List<CeldaExcel>>()

        for (filaIdx in 0 until numFilas) {
            val celdas = mutableListOf<CeldaExcel>()
            for (colIdx in 0 until numColumnas) {
                val x1 = lineasVert[colIdx].coordenada
                val x2 = lineasVert[colIdx + 1].coordenada
                val y1 = lineasHoriz[filaIdx].coordenada
                val y2 = lineasHoriz[filaIdx + 1].coordenada

                val textoCelda = extraerTextoEnRegion(x1, y1, x2, y2, textoOcr)

                celdas.add(CeldaExcel(
                    texto = textoCelda,
                    columnaExcel = null,
                    filaExcel = null
                ))
            }
            filas.add(celdas)
        }

        val coordenadas = detectarCoordenadasExcel(filas)
        val filasConCoords = asignarCoordenadas(filas, coordenadas)

        return TableStructure(
            filas = filasConCoords,
            coordenadas = coordenadas
        )
    }

    /**
     * Extrae el texto OCR que cae dentro de una región rectangular.
     */
    private fun extraerTextoEnRegion(
        x1: Int, y1: Int, x2: Int, y2: Int,
        textoOcr: Text
    ): String {
        val palabras = mutableListOf<String>()

        for (block in textoOcr.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val box = element.boundingBox
                    if (box == null) continue

                    val centroX = (box.left + box.right) / 2
                    val centroY = (box.top + box.bottom) / 2

                    if (centroX >= x1 && centroX <= x2 && centroY >= y1 && centroY <= y2) {
                        val textoLimpio = element.text.replace("|", "").trim()
                        if (textoLimpio.isNotEmpty()) {
                            palabras.add(textoLimpio)
                        }
                    }
                }
            }
        }

        return palabras.joinToString(" ")
    }

    /**
     * Detecta coordenadas de Excel (letras de columna y números de fila).
     */
    private fun detectarCoordenadasExcel(filasCeldas: List<List<CeldaExcel>>): CoordenadasExcel {
        val letrasColumna = mutableMapOf<Int, String>()
        val numerosFila = mutableMapOf<Int, Int>()

        // Detectar letras de columna en la primera fila
        if (filasCeldas.isNotEmpty() && filasCeldas[0].isNotEmpty()) {
            for ((colIdx, celda) in filasCeldas[0].withIndex()) {
                val texto = celda.texto.uppercase()
                if (texto.matches(Regex("^[A-Z]{1,3}$"))) {
                    letrasColumna[colIdx] = texto
                }
            }
        }

        // Detectar números de fila en la primera columna
        if (filasCeldas.isNotEmpty()) {
            for ((filaIdx, fila) in filasCeldas.withIndex()) {
                if (fila.isNotEmpty()) {
                    val texto = fila[0].texto.uppercase()
                    if (texto.matches(Regex("^\\d{1,4}$"))) {
                        numerosFila[filaIdx] = texto.toInt()
                    }
                }
            }
        }

        return CoordenadasExcel(letrasColumna, numerosFila)
    }

    /**
     * Asigna coordenadas de Excel a cada celda de datos.
     */
    private fun asignarCoordenadas(
        filasCeldas: List<List<CeldaExcel>>,
        coordenadas: CoordenadasExcel
    ): List<List<CeldaExcel>> {
        val letrasColumna = coordenadas.letrasColumna
        val numerosFila = coordenadas.numerosFila

        fun letraAIndice(letra: String): Int {
            var resultado = 0
            for (c in letra) {
                resultado = resultado * 26 + (c.code - 'A'.code + 1)
            }
            return resultado - 1
        }

        val letrasOrdenadas = letrasColumna.entries.sortedBy { it.key }
        val usanCoordenadasColumna = letrasOrdenadas.isNotEmpty() &&
                letrasOrdenadas.first().value.equals("A", ignoreCase = true)

        val numerosOrdenados = numerosFila.entries.sortedBy { it.key }
        val usanCoordenadasFila = numerosOrdenados.isNotEmpty() &&
                numerosOrdenados.first().value == 1

        return filasCeldas.mapIndexed { filaIdx, fila ->
            fila.mapIndexed { colIdx, celda ->
                val texto = celda.texto.uppercase()

                // Si la celda es una letra de columna detectada, conservar su índice de columna real
                if (letrasColumna.containsKey(colIdx) && letrasColumna[colIdx] == texto) {
                    celda.copy(columnaExcel = letraAIndice(texto))
                }
                // Si la celda es un número de fila detectado, conservar el número real de Excel
                else if (numerosFila.containsKey(filaIdx) && numerosFila[filaIdx]?.toString() == texto) {
                    celda.copy(filaExcel = numerosFila[filaIdx]!!)
                }
                // Celda de datos: mapeo secuencial desde A1
                else {
                    val columnaExcel = if (usanCoordenadasColumna) {
                        val cabecera = letrasOrdenadas.lastOrNull { it.key <= colIdx }
                        if (cabecera != null) {
                            letraAIndice(cabecera.value) + (colIdx - cabecera.key)
                        } else {
                            colIdx
                        }
                    } else {
                        colIdx
                    }
                    val filaExcel = if (usanCoordenadasFila) {
                        val cabecera = numerosOrdenados.lastOrNull { it.key <= filaIdx }
                        if (cabecera != null) {
                            cabecera.value + (filaIdx - cabecera.key)
                        } else {
                            filaIdx + 1
                        }
                    } else {
                        filaIdx + 1
                    }
                    celda.copy(columnaExcel = columnaExcel, filaExcel = filaExcel)
                }
            }
        }
    }
}