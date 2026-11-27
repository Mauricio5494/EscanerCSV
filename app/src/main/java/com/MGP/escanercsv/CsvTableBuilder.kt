package com.MGP.escanercsv

import android.util.Log
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.Text.Element
import com.google.mlkit.vision.text.Text.Line
import com.google.mlkit.vision.text.Text.TextBlock

/**
 * Construye un CSV a partir del resultado de OCR de ML Kit, reconstruyendo la
 * estructura de tabla a partir de las coordenadas boundingBox de cada palabra
 * (Element).
 *
 * Estrategia simplificada y robusta:
 * 1. Recopilar todas las palabras (Element) con su boundingBox.
 * 2. Detectar filas agrupando palabras por coordenada Y (umbral dinámico:
 *    0.6 × altura mediana).
 * 3. Dentro de cada fila, ordenar por X y agrupar palabras consecutivas en
 *    una misma celda si el gap horizontal es pequeño (umbral dinámico:
 *    0.5 × ancho mediano de la fila) y hay solapamiento vertical ≥ 50%.
 * 4. Cada fila se convierte en una lista de celdas (textos). Se rellenan
 *    filas cortas con cadenas vacías hasta alcanzar el máximo de columnas.
 * 5. Generar CSV con CRLF y separador ";" (Excel en español).
 */
object CsvTableBuilder {

    private const val TAG = "CsvTableBuilder"

    // Fracción de la altura mediana para agrupar filas (Y)
    private const val ROW_MERGE_FACTOR = 0.6f

    // Fracción del ancho mediano global para decidir si dos palabras son la misma celda (X)
    private const val CELL_MERGE_FACTOR = 0.5f

    // Solapamiento vertical mínimo (fracción de la altura menor) para considerar
    // dos palabras como misma celda
    private const val MIN_Y_OVERLAP_FACTOR = 0.5f

    // Salto de línea que Excel reconoce como separación de fila (CRLF)
    private const val LINE_END = "\r\n"

    /**
     * Una celda de la tabla con sus coordenadas de Excel (si se detectaron).
     * columnaExcel: índice de columna de Excel (0=A, 1=B, 2=C...), null si no aplica.
     * filaExcel: número de fila de Excel (1, 2, 3...), null si no aplica.
     */
    data class CeldaExcel(
        val texto: String,
        val columnaExcel: Int? = null,
        val filaExcel: Int? = null
    )

    /**
     * Devuelve la estructura de tabla detectada como lista de filas, cada una con
     * sus celdas (textos). Todas las filas tienen la misma cantidad de columnas
     * (las cortas se rellenan con strings vacíos).
     */
    fun buildTableStructure(result: Text): List<List<String>> {
        return buildTableStructureConCoordenadas(result)
            .map { fila -> fila.map { it.texto } }
    }

    /**
     * Devuelve la estructura de tabla detectada con coordenadas de Excel para cada celda.
     * Detecta letras de columna (A, B, C...) y números de fila (1, 2, 3...) del margen
     * de Excel y las usa para posicionar cada celda de datos en su celda correcta del XLSX.
     *
     * Las coordenadas de Excel se detectan así:
     * - Letras de columna: celdas con solo letras mayúsculas (1-3 letras) en la parte superior.
     * - Números de fila: celdas con solo dígitos (1-4 dígitos) en el lado izquierdo.
     *
     * Las celdas que son coordenadas de Excel se mantienen en su posición (con columnaExcel
     * y/o filaExcel poblados), y las celdas de datos reciben su columnaExcel y filaExcel
     * calculados a partir de su posición relativa a las coordenadas detectadas.
     */
    fun buildTableStructureConCoordenadas(result: Text): List<List<CeldaExcel>> {
        // 1. Recopilar todas las palabras (Element) con sus boundingBox.
        val words = mutableListOf<Word>()
        for (block in result.textBlocks) {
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

        // 3. Detectar celdas dentro de cada fila por X (umbral GLOBAL basado en ancho mediano)
        val allWidths = words.map { it.right - it.left }
        val medianWGlobal = mediana(allWidths.map { it.toFloat() })
        val T_x = medianWGlobal * CELL_MERGE_FACTOR

        val filasCeldas = mutableListOf<List<CeldaExcel>>()
        for (row in rows) {
            val celdas = mutableListOf<CeldaExcel>()
            var current = mutableListOf(row.first())

            for (i in 1 until row.size) {
                val w = row[i]
                val prev = current.last()
                val gapX = w.left - prev.right
                val overlapY = kotlin.math.min(prev.bottom, w.bottom) - kotlin.math.max(prev.top, w.top)
                val mismaCelda = (gapX <= T_x) &&
                        (overlapY >= kotlin.math.min(prev.bottom - prev.top, w.bottom - w.top) * MIN_Y_OVERLAP_FACTOR)

                if (mismaCelda) {
                    current.add(w)
                } else {
                    celdas.add(mergeWords(current))
                    current = mutableListOf(w)
                }
            }
            celdas.add(mergeWords(current))
            filasCeldas.add(celdas)
        }

        // 4. Detectar coordenadas de Excel (letras de columna y números de fila)
        val coordenadas = detectarCoordenadasExcel(filasCeldas)

        // 5. Asignar coordenadas de Excel a cada celda de datos
        return asignarCoordenadas(filasCeldas, coordenadas)
    }

    /**
     * Fusiona una lista de palabras en una sola celda, uniendo sus textos con espacio.
     */
    private fun mergeWords(palabras: List<Word>): CeldaExcel {
        val texto = palabras.joinToString(" ") { it.text }
        return CeldaExcel(
            texto = texto,
            columnaExcel = null,
            filaExcel = null
        )
    }

    /**
     * Detecta coordenadas de Excel en la tabla:
     * - Letras de columna: celdas con solo letras mayúsculas (1-3 letras).
     * - Números de fila: celdas con solo dígitos (1-4 dígitos).
     *
     * Devuelve un objeto con:
     * - letrasColumna: mapa de índice de columna (en la matriz de celdas) → letra de Excel
     * - numerosFila: mapa de índice de fila (en la matriz de celdas) → número de Excel
     */
    private data class CoordenadasExcel(
        val letrasColumna: Map<Int, String> = emptyMap(),
        val numerosFila: Map<Int, Int> = emptyMap()
    )

    private fun detectarCoordenadasExcel(filasCeldas: List<List<CeldaExcel>>): CoordenadasExcel {
        val letrasPorFila = mutableMapOf<Int, MutableList<Pair<Int, String>>>()
        val numerosPorColumna = mutableMapOf<Int, MutableList<Pair<Int, Int>>>()

        // Las letras de columna solo aparecen en las primeras filas (margen superior de Excel).
        // Los números de fila solo aparecen en las primeras columnas (margen izquierdo de Excel).
        // Esto evita confundir datos numéricos de la tabla (Subtotal, Impuesto, etc.) con números de fila.
        val MAX_FILA_LETRAS = 2   // solo filas 0 y 1 pueden contener letras de columna
        val MAX_COL_NUMEROS = 2   // solo columnas 0 y 1 pueden contener números de fila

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

    /**
     * Asigna coordenadas de Excel a cada celda de datos.
     *
     * Estrategia: mapeo secuencial desde A1 como base. Las coordenadas de Excel detectadas
     * (letras de columna y números de fila) se usan para las celdas que son encabezados de
     * columna o números de fila, y para validar el mapeo. Las celdas de datos reciben
     * coordenadas basadas en su posición en la matriz (colIdx → A,B,C..., filaIdx → 1,2,3...).
     *
     * Si se detectaron letras de columna que empiezan en A y números de fila que empiezan en 1,
     * se usan para ajustar el mapeo y asegurar consistencia con la hoja original.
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

        // Determinar si las letras detectadas forman una secuencia válida empezando en A
        val letrasOrdenadas = letrasColumna.entries.sortedBy { it.key }
        val usanCoordenadasColumna = letrasOrdenadas.isNotEmpty() &&
                letrasOrdenadas.first().value.equals("A", ignoreCase = true)

        // Determinar si los números detectados forman una secuencia válida empezando en 1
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
                    // Si usamos coordenadas detectadas válidas, ajustar por offset
                    val columnaExcel = if (usanCoordenadasColumna) {
                        // Buscar la letra de columna más cercana a la izquierda para calcular offset
                        val cabecera = letrasOrdenadas.lastOrNull { it.key <= colIdx }
                        cabecera?.let {
                            letraAIndice(it.value) + (colIdx - it.key)
                        } ?: colIdx
                    } else {
                        colIdx
                    }
                    val filaExcel = if (usanCoordenadasFila) {
                        // Buscar el número de fila más cercano arriba para calcular offset
                        val cabecera = numerosOrdenados.lastOrNull { it.key <= filaIdx }
                        cabecera?.let {
                            it.value + (filaIdx - it.key)
                        } ?: (filaIdx + 1)
                    } else {
                        filaIdx + 1
                    }
                    celda.copy(columnaExcel = columnaExcel, filaExcel = filaExcel)
                }
            }
        }
    }

    /**
     * Convierte el resultado de OCR en una cadena CSV con estructura de tabla.
     * @param separador delimitador de campos: ";" para Excel de escritorio en español,
     *                  "," para Excel móvil y la mayoría de programas en inglés.
     */
    fun buildCsvFromText(result: Text, separador: String = ";"): String {
        val rows = buildTableStructure(result)
        val csvBuilder = StringBuilder()

        for (row in rows) {
            csvBuilder.append(row.joinToString(separador) { escapeCsvField(it, separador) })
            csvBuilder.append(LINE_END)
        }

        return csvBuilder.toString()
    }

    /**
     * Devuelve el valor mediano de una lista de floats.
     */
    private fun mediana(valores: List<Float>): Float {
        if (valores.isEmpty()) return 0f
        val s = valores.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2f
    }

    /**
     * Escapa un campo CSV según RFC 4180: si contiene el separador, comilla doble o salto de
     * línea, se envuelve entre comillas dobles y las comillas internas se duplican.
     */
    private fun escapeCsvField(value: String, separador: String): String {
        if (value.contains(separador) || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"${value.replace("\"", "\"\"")}\""
        }
        return value
    }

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
     * (1, 2, 3, ...) en el lado izquierdo. Si encuentra ambos, retorna true.
     */
    fun detectarHojaCalculo(resultado: Text): Boolean {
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
}
