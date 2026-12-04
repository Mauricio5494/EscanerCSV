package com.MGP.escanercsv.tabla

import android.util.Log
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.Text.Element
import com.google.mlkit.vision.text.Text.Line
import com.google.mlkit.vision.text.Text.TextBlock

/**
 * Detector y constructor de tablas a partir de resultados de OCR (ML Kit Text).
 *
 * Esta clase es reutilizable desde cualquier parte de la app (cámara, galería, PDF, etc.)
 * y centraliza la lógica de:
 * 1. Detectar si el texto OCR parece una hoja de cálculo / tabla.
 * 2. Reconstruir la estructura de tabla a partir de los boundingBox de cada palabra.
 * 3. Detectar coordenadas tipo Excel (letras de columna y números de fila).
 * 4. Asignar coordenadas de Excel a cada celda de datos.
 *
 * Mejoras para PDFs complejos:
 * - Se detecta una grilla global de columnas basada en los límites X de todas las palabras.
 * - Todas las filas se rellenan al mismo número de columnas (las celdas vacías se completan con "").
 * - Se asignan coordenadas Excel secuenciales para garantizar estructura 1:1 en XLSX.
 *
 * Uso:
 *   val detector = TableDetector.create()
 *   if (detector.esHojaDeCalculo(textoOcr)) {
 *       val estructura = detector.construirEstructura(textoOcr)
 *       // estructura.filas -> List<List<CeldaExcel>> (todas las filas same length)
 *       // estructura.coordenadas -> CoordenadasExcel
 *   }
 */
class TableDetector {

    companion object {
        private const val TAG = "TableDetector"

        // Fracción de la altura mediana para agrupar filas (Y)
        private const val ROW_MERGE_FACTOR = 0.6f

        // Fracción del ancho mediano para decidir si dos palabras son la misma celda (X)
        private const val CELL_MERGE_FACTOR = 0.5f

        // Solapamiento vertical mínimo (fracción de la altura menor) para considerar
        // dos palabras como misma celda
        private const val MIN_Y_OVERLAP_FACTOR = 0.5f

        // Máximo de filas superiores donde se buscan letras de columna (margen superior de Excel)
        private const val MAX_FILA_LETRAS = 2

        // Máximo de columnas izquierdas donde se buscan números de fila (margen izquierdo de Excel)
        private const val MAX_COL_NUMEROS = 2

        @JvmStatic
        fun create(): TableDetector = TableDetector()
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

    /** Una palabra con sus coordenadas de boundingBox. */
    private data class Word(
        val text: String,
        var left: Int,
        var top: Int,
        var right: Int,
        var bottom: Int
    )

    /**
     * Detecta si el resultado de OCR parece una hoja de cálculo (Excel / LibreOffice Calc).
     * Busca letras de columna (A, B, ..., Z, AA, ...) en la parte superior y números de fila
     * (1, 2, 3, ...) en el lado izquierdo.
     */
    fun esHojaDeCalculo(resultado: Text): Boolean {
        var tieneLetrasColumna = false
        var tieneNumerosFila = false

        fun evaluarTexto(texto: String) {
            val mayus = texto.uppercase()
            Regex("[A-Z]+").findAll(mayus).forEach { grupo ->
                if (!tieneLetrasColumna && grupo.value.matches(Regex("^[A-Z]{1,3}$"))) {
                    tieneLetrasColumna = true
                }
            }
            Regex("\\d+").findAll(mayus).forEach { grupo ->
                if (!tieneNumerosFila && grupo.value.matches(Regex("^\\d{1,4}$"))) {
                    tieneNumerosFila = true
                }
            }
        }

        for (block in resultado.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val texto = element.text.orEmpty()
                    if (texto.isNotEmpty()) {
                        evaluarTexto(texto)
                    }
                    if (tieneLetrasColumna && tieneNumerosFila) {
                        return true
                    }
                }
            }
        }
        return false
    }

    /**
     * Construye la estructura completa de tabla a partir del resultado de OCR.
     *
     * @param resultado objeto Text de ML Kit con bloques, líneas y elementos con boundingBox.
     * @return TableStructure con las filas de celdas (todas mismo largo) y coordenadas de Excel.
     */
    fun construirEstructura(resultado: Text): TableStructure {
        val filasConCoordenadas = construirFilasConCoordenadas(resultado)
        val coordenadas = detectarCoordenadasExcel(filasConCoordenadas)
        val filasConCoordsAsignadas = asignarCoordenadas(filasConCoordenadas, coordenadas)
        return TableStructure(filas = filasConCoordsAsignadas, coordenadas = coordenadas)
    }

    /**
     * Construye solo la estructura simple de tabla (filas de strings sin coordenadas de Excel).
     * Útil para generar CSV o HTML donde no se necesitan coordenadas.
     * Todas las filas tienen el mismo número de columnas.
     */
    fun construirEstructuraSimple(resultado: Text): List<List<String>> {
        return construirEstructura(resultado).filas
            .map { fila -> fila.map { it.texto } }
    }

    // ==================== Lógica interna ====================

    private fun construirFilasConCoordenadas(resultado: Text): List<List<CeldaExcel>> {
        // 1. Recopilar todas las palabras (Element) con sus boundingBox.
        val words = mutableListOf<Word>()
        for (block in resultado.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val box = element.boundingBox
                    if (box == null) continue

                    val textoLimpio = element.text.replace("|", "").trim()
                    if (textoLimpio.isEmpty()) continue

                    val partes = textoLimpio.split(";")
                    val anchoPorParte = (box.right - box.left).toFloat() / kotlin.math.max(partes.size, 1)
                    for (i in partes.indices) {
                        val textoParte = partes[i].trim()
                        if (textoParte.isEmpty()) continue
                        words.add(Word(
                            text = textoParte,
                            left = (box.left + i * anchoPorParte).toInt(),
                            top = box.top,
                            right = (box.left + (i + 1) * anchoPorParte).toInt(),
                            bottom = box.bottom
                        ))
                    }
                }
            }
        }

        if (words.isEmpty()) {
            return emptyList()
        }

        // 2. Detectar filas por Y (umbral dinámico basado en altura mediana)
        val rows = detectarFilasPorY(words)

        if (rows.isEmpty()) {
            return emptyList()
        }

        // 3. Detectar límites de columna globales basados en todos los bordes X de las palabras
        val limitesColumna = detectarLimitesColumnaGlobal(rows)

        // 4. Asignar cada palabra a una columna basada en su centro X
        val filasCeldas = filasPorColumna(rows, limitesColumna)

        return filasCeldas
    }

    /**
     * Detecta filas agrupando palabras por coordenada Y.
     */
    private fun detectarFilasPorY(words: List<Word>): List<List<Word>> {
        val medianH = mediana(words.map { (it.bottom - it.top).toFloat() })
        val T_y = medianH * ROW_MERGE_FACTOR

        val sortedByY = words.sortedBy { (it.top + it.bottom) / 2f }
        val rows = mutableListOf<List<Word>>()
        var currentRow = mutableListOf(sortedByY.first())

        for (i in 1 until sortedByY.size) {
            val w = sortedByY[i]
            val prevCy = (currentRow.last().top + currentRow.last().bottom) / 2f
            val cy = (w.top + w.bottom) / 2f
            if (kotlin.math.abs(cy - prevCy) <= T_y) {
                currentRow.add(w)
            } else {
                rows.add(currentRow.sortedBy { (it.left + it.right) / 2f })
                currentRow = mutableListOf(w)
            }
        }
        rows.add(currentRow.sortedBy { (it.left + it.right) / 2f })

        return rows
    }

    /**
     * Detecta límites de columna globales basados en los bordes X de todas las palabras.
     * Une bordes que estén muy cerca entre sí para formar una sola línea de columna.
     */
    private fun detectarLimitesColumnaGlobal(rows: List<List<Word>>): List<Int> {
        // Recopilar todos los bordes izquierdo y derecho de todas las palabras
        val todosLosBordes = mutableListOf<Int>()
        for (row in rows) {
            for (w in row) {
                todosLosBordes.add(w.left)
                todosLosBordes.add(w.right)
            }
        }

        if (todosLosBordes.isEmpty()) {
            return emptyList()
        }

        // Ordenar y eliminar duplicados cercanos (umbral de 5 px)
        val bordesOrdenados = todosLosBordes.distinct().sorted()
        val limites = mutableListOf<Int>()
        var limiteActual = bordesOrdenados.first()
        limites.add(limiteActual)

        for (borde in bordesOrdenados.drop(1)) {
            if (borde - limiteActual > 5) {
                // Nuevo límite de columna
                limiteActual = borde
                limites.add(borde)
            }
        }

        return limites
    }

    /**
     * Asigna cada palabra a una columna basada en su centro X y los límites de columna.
     * Rellena celdas vacías con strings vacíos para que todas las filas tengan el mismo largo.
     */
    private fun filasPorColumna(
        rows: List<List<Word>>,
        limitesColumna: List<Int>
    ): List<List<CeldaExcel>> {
        val numColumnas = limitesColumna.size - 1
        if (numColumnas <= 0) {
            // Si no hay límites válidos, devolver una columna por fila
            return rows.map { row ->
                row.map { w -> CeldaExcel(texto = w.text, columnaExcel = null, filaExcel = null) }
            }
        }

        return rows.map { row ->
            val celdas = Array(numColumnas) { CeldaExcel(texto = "", columnaExcel = null, filaExcel = null) }

            for (w in row) {
                val centroX = (w.left + w.right) / 2
                // Encontrar qué columna pertenece esta palabra
                var columnaAsignada = 0
                for (i in 0 until limitesColumna.size - 1) {
                    if (centroX >= limitesColumna[i]) {
                        columnaAsignada = i
                    } else {
                        break
                    }
                }
                // Si está exactamente en el último borde, asignar a la última columna
                if (centroX >= limitesColumna.last()) {
                    columnaAsignada = numColumnas - 1
                }

                // Acumular texto en la celda (por si hay múltiples palabras en la misma celda)
                val celdaActual = celdas[columnaAsignada]
                val nuevoTexto = if (celdaActual.texto.isNotEmpty()) {
                    "${celdaActual.texto} ${w.text}"
                } else {
                    w.text
                }
                celdas[columnaAsignada] = CeldaExcel(
                    texto = nuevoTexto,
                    columnaExcel = null,
                    filaExcel = null
                )
            }

            celdas.toList()
        }
    }

    private fun mergeWords(palabras: List<Word>): CeldaExcel {
        val texto = palabras.joinToString(" ") { it.text }
        return CeldaExcel(
            texto = texto,
            columnaExcel = null,
            filaExcel = null
        )
    }

    private fun detectarCoordenadasExcel(filasCeldas: List<List<CeldaExcel>>): CoordenadasExcel {
        val letrasPorFila = mutableMapOf<Int, MutableList<Pair<Int, String>>>()
        val numerosPorColumna = mutableMapOf<Int, MutableList<Pair<Int, Int>>>()

        // Las letras de columna solo aparecen en las primeras filas (margen superior de Excel).
        // Los números de fila solo aparecen en las primeras columnas (margen izquierdo de Excel).
        for ((filaIdx, fila) in filasCeldas.withIndex()) {
            if (filaIdx > MAX_FILA_LETRAS) continue
            for ((colIdx, celda) in fila.withIndex()) {
                val texto = celda.texto.uppercase()
                if (texto.matches(Regex("^[A-Z]{1,3}$"))) {
                    letrasPorFila.getOrPut(filaIdx) { mutableListOf() }.add(colIdx to texto)
                }
            }
        }

        for (colIdx in 0 until MAX_COL_NUMEROS) {
            for ((filaIdx, fila) in filasCeldas.withIndex()) {
                if (colIdx >= fila.size) continue
                val celda = fila[colIdx]
                val texto = celda.texto.uppercase()
                if (texto.matches(Regex("^\\d{1,4}$"))) {
                    numerosPorColumna.getOrPut(colIdx) { mutableListOf() }.add(filaIdx to texto.toInt())
                }
            }
        }

        val letrasColumna = mutableMapOf<Int, String>()
        var mejorFilaLetras = -1
        var maxLetrasDistintas = 0
        for ((filaIdx, letras) in letrasPorFila) {
            val distintas = letras.map { it.second }.distinct().size
            if (distintas > maxLetrasDistintas) {
                maxLetrasDistintas = distintas
                mejorFilaLetras = filaIdx
            }
        }
        if (mejorFilaLetras >= 0) {
            val letrasFila = letrasPorFila[mejorFilaLetras] ?: emptyList()
            val letrasOrdenadas = letrasFila.sortedBy { it.first }
            for ((colIdx, letra) in letrasOrdenadas) {
                letrasColumna[colIdx] = letra
            }
        }

        val numerosFila = mutableMapOf<Int, Int>()
        var mejorColNumeros = -1
        var maxNumerosDistintos = 0
        for ((colIdx, numeros) in numerosPorColumna) {
            val distintos = numeros.map { it.second }.distinct().size
            if (distintos > maxNumerosDistintos) {
                maxNumerosDistintos = distintos
                mejorColNumeros = colIdx
            }
        }
        if (mejorColNumeros >= 0) {
            val numerosCol = numerosPorColumna[mejorColNumeros] ?: emptyList()
            val numerosOrdenados = numerosCol.sortedBy { it.first }
            for ((filaIdx, numero) in numerosOrdenados) {
                numerosFila[filaIdx] = numero
            }
        }

        return CoordenadasExcel(letrasColumna, numerosFila)
    }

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

        // Determinar si las letras detectadas forman una secuencia válida empezando en A
        val letrasLista = letrasColumna.entries.toList().sortedBy { it.key }
        val usanCoordenadasColumna = letrasLista.isNotEmpty() &&
                letrasLista.first().value.equals("A", ignoreCase = true)

        // Determinar si los números detectados forman una secuencia válida empezando en 1
        val numerosLista = numerosFila.entries.toList().sortedBy { it.key }
        val usanCoordenadasFila = numerosLista.isNotEmpty() &&
                numerosLista.first().value == 1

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
                        var cabeceraIdx = -1
                        var cabeceraValor = ""
                        for (i in letrasLista.indices.reversed()) {
                            val par = letrasLista[i]
                            if (par.key <= colIdx) {
                                cabeceraIdx = par.key
                                cabeceraValor = par.value
                                break
                            }
                        }
                        if (cabeceraIdx >= 0) {
                            letraAIndice(cabeceraValor) + (colIdx - cabeceraIdx)
                        } else {
                            colIdx
                        }
                    } else {
                        colIdx
                    }
                    val filaExcel = if (usanCoordenadasFila) {
                        var cabeceraIdx = -1
                        var cabeceraValor = 0
                        for (i in numerosLista.indices.reversed()) {
                            val par = numerosLista[i]
                            if (par.key <= filaIdx) {
                                cabeceraIdx = par.key
                                cabeceraValor = par.value
                                break
                            }
                        }
                        if (cabeceraIdx >= 0) {
                            cabeceraValor + (filaIdx - cabeceraIdx)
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

    private fun mediana(valores: List<Float>): Float {
        if (valores.isEmpty()) return 0f
        val s = valores.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2f
    }
}
