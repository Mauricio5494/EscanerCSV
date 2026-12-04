package com.MGP.escanercsv.pdf

import android.util.Log
import com.MGP.escanercsv.tabla.TableDetector
import com.MGP.escanercsv.tabla.TableDetector.CeldaExcel
import com.MGP.escanercsv.tabla.TableDetector.CoordenadasExcel
import com.MGP.escanercsv.tabla.TableDetector.TableStructure

/** Umbral vertical (puntos PDF) para agrupar textos en la misma fila. */
const val ROW_Y_THRESHOLD = 3f
/** Umbral X (puntos PDF) para unir fragmentos adyacentes en una misma palabra. */
const val PALABRA_GAP_X = 2f
/** Umbral de gap vertical entre filas para separar bloques de tabla diferentes (títulos, gráficos, tablas). */
const val BLOCK_Y_GAP_THRESHOLD = 20f
/** Número mínimo de filas en un bloque para considerar firma de inicio variada (tablas intercaladas). */
const val BLOCK_SUBDIVIDE_MIN_FILAS = 15
/** Umbral para considerar que todas las filas de un bloque comparten la misma firma de inicio (misma X de la primera palabra). */
const val FIRMA_INICIO_UMBRAL = 15f
/** Umbral X para considerar dos filas compatibles (misma tabla) al comparar posiciones de inicio desde el principio. */
const val COMPATIBLES_X_UMBRAL = 10f
/** Umbral de clustering X para detección de columnas por moda. */
const val COLUMNAS_MODA_CLUSTER_UMBRAL = 15f
/** Distancia máxima para considerar que una palabra pertenece a una columna detectada. */
const val COLUMNAS_MODA_CERCANIA = 10f

private const val TAG_UTILS = "PdfTableUtils"

data class TextoConCoordenadas(
    val texto: String,
    val x: Float,
    val y: Float,
    val ancho: Float,
    val alto: Float
) {
    fun finX() = x + ancho
}

data class PalabraConCoordenadas(
    val texto: String,
    val x: Float,
    val y: Float,
    val ancho: Float,
    val alto: Float
) {
    fun centroX() = x + ancho / 2f
    fun finX() = x + ancho
}

/** Agrupa fragmentos en filas por proximidad vertical (Y), ordenando cada fila por X.
 *  La entrada debe venir ordenada por Y (PdfTableExtractor ya la ordena). */
fun agruparEnFilas(textos: List<TextoConCoordenadas>): List<List<TextoConCoordenadas>> {
    if (textos.isEmpty()) return emptyList()
    val filas = mutableListOf<MutableList<TextoConCoordenadas>>()
    for (texto in textos) {
        val filaEncontrada = filas.firstOrNull { fila ->
            fila.lastOrNull()?.let { Math.abs(it.y - texto.y) < ROW_Y_THRESHOLD } == true
        }
        if (filaEncontrada != null) {
            filaEncontrada.add(texto)
        } else {
            filas.add(mutableListOf(texto))
        }
    }
    return filas.map { it.sortedBy { it.x } }.filter { it.isNotEmpty() }
}

/** Fusiona fragmentos adyacentes en una misma fila en palabras, usando un umbral de gap X. */
fun aglutinarEnPalabras(fila: List<TextoConCoordenadas>): List<PalabraConCoordenadas> {
    if (fila.isEmpty()) return emptyList()
    val palabras = mutableListOf<PalabraConCoordenadas>()
    var sb = StringBuilder()
    var xInicio = fila[0].x
    var y = fila[0].y
    var altoMax = fila[0].alto
    var ultimo: TextoConCoordenadas? = null
    for (f in fila) {
        if (ultimo != null) {
            val gap = f.x - ultimo.finX()
            if (gap <= PALABRA_GAP_X) {
                sb.append(f.texto)
                altoMax = kotlin.math.max(altoMax, f.alto)
            } else {
                palabras.add(PalabraConCoordenadas(sb.toString(), xInicio, y, ultimo.finX() - xInicio, altoMax))
                sb.setLength(0)
                sb.append(f.texto)
                xInicio = f.x
                altoMax = f.alto
            }
        } else {
            sb.append(f.texto)
        }
        ultimo = f
    }
    if (sb.isNotEmpty() && ultimo != null) {
        palabras.add(PalabraConCoordenadas(sb.toString(), xInicio, y, ultimo.finX() - xInicio, altoMax))
    }
    return palabras
}

/** "Firma X" de una fila: posiciones X de inicio de cada palabra, redondeadas al entero. */
private fun firmaX(fila: List<PalabraConCoordenadas>): List<Int> {
    return fila.map { Math.round(it.x).toInt() }
}

/** Dos filas son compatibles (pertenecen a la misma tabla) si las posiciones X de inicio
 *  de sus palabras, comparadas desde el principio hasta la mas corta, estan todas cercanas.
 *  No exige el mismo numero de palabras, asi que encabezados con texto dividido
 *  (ej. "Precio unit." en 2 fragmentos) encajan con filas de datos. */
private fun compatibles(a: List<PalabraConCoordenadas>, b: List<PalabraConCoordenadas>, umbralX: Float): Boolean {
    val n = kotlin.math.min(a.size, b.size)
    if (n < 2) return false
    for (i in 0 until n) {
        if (kotlin.math.abs(a[i].x - b[i].x) > umbralX) return false
    }
    return true
}

/** Clustering de posiciones X comparando con promedio del cluster. */
private fun clusterizarX(xs: List<Float>, umbral: Float): List<Float> {
    if (xs.isEmpty()) return emptyList()
    val sorted = xs.sorted()
    val clusters = mutableListOf<Float>()
    val actual = mutableListOf<Float>()
    actual.add(sorted.first())
    for (i in 1 until sorted.size) {
        val x = sorted[i]
        val prom = actual.average()
        if (x - prom <= umbral) {
            actual.add(x)
        } else {
            clusters.add(promedio(actual))
            actual.clear()
            actual.add(x)
        }
    }
    clusters.add(promedio(actual))
    return clusters
}

private fun promedio(l: List<Float>): Float = l.sum() / l.size

/** Detecta columnas por moda: posiciones X de inicio de palabra que aparecen en >= minFilas filas distintas. */
private fun detectarColumnasPorModa(filasPalabras: List<List<PalabraConCoordenadas>>, minFilas: Int): List<Float> {
    val entradas = mutableListOf<Pair<Float, Int>>()
    for (fi in filasPalabras.indices) {
        for (p in filasPalabras[fi]) {
            entradas.add(p.x to fi)
        }
    }
    entradas.sortBy { it.first }
    val todosX = entradas.map { it.first }
    val clusters = clusterizarX(todosX, COLUMNAS_MODA_CLUSTER_UMBRAL)

    val columnas = mutableListOf<Float>()
    for (c in clusters) {
        val filasConCluster = mutableSetOf<Int>()
        for ((x, fi) in entradas) {
            if (kotlin.math.abs(x - c) <= COLUMNAS_MODA_CERCANIA) filasConCluster.add(fi)
        }
        if (filasConCluster.size >= minFilas) columnas.add(c)
    }
    return columnas.sorted()
}

/** Cuenta cuántas palabras de la fila encajan en alguna columna detectada (por centroX cercano). */
private fun coincidenciasConColumnas(fila: List<PalabraConCoordenadas>, columnas: List<Float>): Int {
    var c = 0
    for (p in fila) {
        for (col in columnas) {
            if (kotlin.math.abs(p.centroX() - col) <= COLUMNAS_MODA_CERCANIA) { c++; break }
        }
    }
    return c
}

/** Identifica el encabezado: la fila con menos coincidencias con columnas detectadas. */
private fun encontrarEncabezado(filasPalabras: List<List<PalabraConCoordenadas>>, columnas: List<Float>): Int {
    var mejorIdx = 0
    var minCoinc = Int.MAX_VALUE
    for (fi in filasPalabras.indices) {
        val coinc = coincidenciasConColumnas(filasPalabras[fi], columnas)
        if (coinc < minCoinc) { minCoinc = coinc; mejorIdx = fi }
    }
    return mejorIdx
}

/** Asigna palabras de una fila a columnas por rank (i-ésima palabra -> i-ésima columna).
 *  Rellena celdas vacías; concatena palabras que sobren en la última columna. */
private fun asignarPorRank(fila: List<PalabraConCoordenadas>, numCol: Int): List<String> {
    val row = Array(numCol) { "" }
    for (i in fila.indices) {
        if (i < numCol) {
            row[i] = if (row[i].isNotEmpty()) "$row[i] ${fila[i].texto}" else fila[i].texto
        } else {
            row[numCol - 1] = if (row[numCol - 1].isNotEmpty()) "$row[numCol - 1] ${fila[i].texto}" else fila[i].texto
        }
    }
    return row.toList()
}

/** Asigna palabras de una fila a columnas por proximidad X (centroX más cercano).
 *  Sin marcador 'usada': cada palabra se asigna independientemente a su columna más cercana,
 *  evitando intercambios de columnas cuando dos palabras caen en el mismo hueco inter-columnal. */
private fun asignarPorProximidad(fila: List<PalabraConCoordenadas>, columnas: List<Float>): List<String> {
    val numCol = columnas.size
    val row = Array(numCol) { "" }
    val ordenadas = fila.sortedBy { it.x }
    for (p in ordenadas) {
        var mejorCol = 0
        var mejorDist = kotlin.math.abs(p.centroX() - columnas[0])
        for (c in 1 until numCol) {
            val dist = kotlin.math.abs(p.centroX() - columnas[c])
            if (dist < mejorDist) { mejorDist = dist; mejorCol = c }
        }
        row[mejorCol] = if (row[mejorCol].isNotEmpty()) "$row[mejorCol] ${p.texto}" else p.texto
    }
    return row.toList()
}

/** Convierte una lista de filas de palabras en una TableStructure.
 *  Detecta columnas por moda, identifica el encabezado, asigna datos y encabezado,
 *  y devuelve la estructura con coordenadas Excel asignadas. Devuelve null si no es una tabla válida. */
private fun procesarTabla(
    filasPalabras: List<List<PalabraConCoordenadas>>,
    pagina: Int,
    hojaIdx: Int
): TableStructure? {
    Log.d(TAG_UTILS, "  procesarTabla: filasEntrada=${filasPalabras.size} pagina=$pagina hojaIdx=$hojaIdx")
    if (filasPalabras.size < 2) {
        Log.d(TAG_UTILS, "  procesarTabla: null por filas < 2")
        return null
    }
    val minFilas = kotlin.math.max(2, filasPalabras.size / 2)
    val columnas = detectarColumnasPorModa(filasPalabras, minFilas)
    Log.d(TAG_UTILS, "  procesarTabla: columnasDetectadas=${columnas.size} posiciones=$columnas minFilas=$minFilas")
    if (columnas.size < 2) {
        Log.d(TAG_UTILS, "  procesarTabla: null por columnas < 2")
        return null
    }

    val encIdx = encontrarEncabezado(filasPalabras, columnas)
    Log.d(TAG_UTILS, "  procesarTabla: encabezadoIdx=$encIdx")

    // Reordenar: encabezado primero, luego filas de datos ordenadas de arriba hacia abajo (Y ascendente)
    val encabezado = filasPalabras[encIdx]
    val filasDatos = filasPalabras.indices.filter { it != encIdx }
        .sortedWith(compareBy { filasPalabras[it].firstOrNull()?.y ?: 0f })
        .map { filasPalabras[it] }

    val ordenadas = mutableListOf<List<PalabraConCoordenadas>>()
    ordenadas.add(encabezado)
    ordenadas.addAll(filasDatos)

    val numCol = columnas.size
    val filasCeldas = ordenadas.mapIndexed { fi, fila ->
        val strings = asignarPorProximidad(fila, columnas)
        Log.d(TAG_UTILS, "    FilaExcel[$fi]: $strings")
        strings.mapIndexed { ci, texto -> CeldaExcel(texto = texto, columnaExcel = null, filaExcel = null) }
    }

    val coordenadas = detectarCoordenadasExcel(filasCeldas)
    val filasConCoords = asignarCoordenadasExcel(filasCeldas, coordenadas)

    return TableStructure(filas = filasConCoords, coordenadas = coordenadas)
}

/**
 * Extrae tablas de una pagina agrupando filas por firma X dominante de forma iterativa.
 * Se usa solo para bloques grandes (>15 filas) que contienen tablas intercaladas
 * sin gaps Y claros entre ellas.
 * Devuelve los bloques ordenados por la Y de su primera fila.
 */
private fun extraerTablasPorFirmaX(
    filasPalabras: List<List<PalabraConCoordenadas>>,
    filasY: List<Float>
): List<List<List<PalabraConCoordenadas>>> {
    val n = filasPalabras.size
    if (n == 0) return emptyList()

    val asignada = BooleanArray(n)
    val tablas = mutableListOf<List<List<PalabraConCoordenadas>>>()

    var progreso = true
    while (progreso) {
        progreso = false
        var mejorIdx = -1
        var mejorConteo = 0

        // Encontrar la fila no asignada con más filas compatibles (firma dominante)
        for (i in 0 until n) {
            if (asignada[i]) continue
            var conteo = 0
            for (j in 0 until n) {
                if (asignada[j]) continue
                if (compatibles(filasPalabras[i], filasPalabras[j], COMPATIBLES_X_UMBRAL)) conteo++
            }
            if (conteo > mejorConteo) { mejorConteo = conteo; mejorIdx = i }
        }

        // Si la firma dominante tiene menos de 3 filas, no hay más tablas válidas
        if (mejorIdx < 0 || mejorConteo < 3) break

        progreso = true

        // Recolectar todas las filas no asignadas compatibles con la firma dominante
        val grupo = mutableListOf<Int>()
        for (j in 0 until n) {
            if (!asignada[j] && compatibles(filasPalabras[mejorIdx], filasPalabras[j], COMPATIBLES_X_UMBRAL)) {
                grupo.add(j)
                asignada[j] = true
            }
        }

        // Ordenar el grupo por Y (orden natural de lectura)
        grupo.sortWith(compareBy { filasY[it] })

        val tabla = grupo.map { filasPalabras[it] }
        tablas.add(tabla)
    }

    // Ordenar tablas por la Y de su primera fila
    return tablas.sortedWith(compareBy { it.firstOrNull()?.firstOrNull()?.y ?: 0f })
}

/** Divide filas en bloques separados por un gap vertical Y grande. */
private fun dividirEnBloquesPorY(
    filasPalabras: List<List<PalabraConCoordenadas>>,
    filasY: List<Float>,
    gapUmbral: Float = BLOCK_Y_GAP_THRESHOLD
): List<Pair<Float, List<List<PalabraConCoordenadas>>>> {
    val bloques = mutableListOf<Pair<Float, MutableList<List<PalabraConCoordenadas>>>>()
    var actual = mutableListOf<List<PalabraConCoordenadas>>()
    var yInicio = filasY.firstOrNull() ?: 0f

    for (i in filasPalabras.indices) {
        if (i > 0 && filasY[i] - filasY[i - 1] > gapUmbral) {
            if (actual.isNotEmpty()) {
                bloques.add(yInicio to actual)
            }
            actual = mutableListOf()
            yInicio = filasY[i]
        }
        actual.add(filasPalabras[i])
    }
    if (actual.isNotEmpty()) {
        bloques.add(yInicio to actual)
    }
    return bloques.map { it.first to it.second.toList() }
}

/** Determina si todas las filas de un bloque comparten la misma firma de inicio
 *  (la primera palabra de cada fila empieza en la misma X, dentro de un umbral). */
private fun mismaFirmaDeInicio(bloque: List<List<PalabraConCoordenadas>>): Boolean {
    if (bloque.isEmpty() || bloque[0].isEmpty()) return false
    val xPrimera = bloque[0].first().x
    return bloque.all { fila ->
        fila.isNotEmpty() && kotlin.math.abs(fila.first().x - xPrimera) <= FIRMA_INICIO_UMBRAL
    }
}

/** Convierte texto con coordenadas en una lista de estructuras de tabla, una por bloque válido.
 *  Divide el texto en bloques por gap vertical Y (títulos, gráficos y tablas quedan separados).
 *  Para bloques pequeños (<=15 filas) o con firma de inicio uniforme, procesa directamente
 *  como una tabla. Para bloques grandes (>15 filas) con firma de inicio variada (tablas
 *  intercaladas sin gaps Y claros), usa extraerTablasPorFirmaX para separarlas.
 *  Devuelve todos los bloques con al menos 2 filas y 2 columnas, ordenados por puntuación. */
fun construirTablaDesdeTextoConCoordenadas(
    textoConCoordenadas: List<TextoConCoordenadas>,
    numColumnasForzadas: Int = 0
): List<TableStructure> {
    Log.d(TAG_UTILS, "construirTablaDesdeTextoConCoordenadas: textosEntrada=${textoConCoordenadas.size}")
    if (textoConCoordenadas.isEmpty()) return emptyList()

    val filasTexto = agruparEnFilas(textoConCoordenadas)
    Log.d(TAG_UTILS, "construirTablaDesdeTextoConCoordenadas: filasAgrupadas=${filasTexto.size}")
    if (filasTexto.isEmpty()) return emptyList()

    // Log de las filas para depurar
    for ((i, fila) in filasTexto.withIndex()) {
        Log.d(TAG_UTILS, "  FilaTexto[$i] Y=${fila.firstOrNull()?.y ?: -1f} textos=${fila.size} contenido=${fila.map { it.texto }.joinToString(" ")}")
    }

    val filasPalabras = filasTexto.map { aglutinarEnPalabras(it) }
    Log.d(TAG_UTILS, "construirTablaDesdeTextoConCoordenadas: filasPalabras=${filasPalabras.size} vacias=${filasPalabras.count { it.isEmpty() }}")
    if (filasPalabras.all { it.isEmpty() }) return emptyList()

    val filasY = filasTexto.map { fila -> fila.firstOrNull()?.y ?: 0f }

    // Dividir en bloques por gap vertical Y (nivel 1)
    val bloquesN1 = dividirEnBloquesPorY(filasPalabras, filasY)
    Log.d(TAG_UTILS, "construirTablaDesdeTextoConCoordenadas: bloquesN1=${bloquesN1.size}")
    for (i in bloquesN1.indices) {
        val (yInicio, bloque) = bloquesN1[i]
        Log.d(TAG_UTILS, "  BloqueN1[$i] YInicio=$yInicio filas=${bloque.size}")
    }

    val resultados = mutableListOf<TableStructure>()
    var hojaIdx = 0

    for ((_, bloque) in bloquesN1) {
        if (bloque.size < 2) {
            Log.d(TAG_UTILS, "  Bloque descartado: filas=${bloque.size} < 2")
            continue
        }

        val esFirmaUniforme = mismaFirmaDeInicio(bloque)
        val esPequeno = bloque.size <= BLOCK_SUBDIVIDE_MIN_FILAS
        Log.d(TAG_UTILS, "  Bloque: filas=${bloque.size} mismaFirmaInicio=$esFirmaUniforme esPequeno=$esPequeno umbral=${BLOCK_SUBDIVIDE_MIN_FILAS}")

        val tablasAProcesar: List<List<List<PalabraConCoordenadas>>>
        if (esPequeno || esFirmaUniforme) {
            tablasAProcesar = listOf(bloque)
        } else {
            tablasAProcesar = extraerTablasPorFirmaX(bloque, filasY)
        }

        for (tabla in tablasAProcesar) {
            hojaIdx++
            val pagina = 1
            val estructura = procesarTabla(tabla, pagina, hojaIdx)
            if (estructura == null) {
                Log.d(TAG_UTILS, "    procesarTabla devolvio null para tabla de ${tabla.size} filas")
            } else {
                val cols = estructura.filas.firstOrNull()?.size ?: 0
                Log.d(TAG_UTILS, "    procesarTabla OK: ${estructura.filas.size} filas x $cols columnas")
                if (estructura.filas.size >= 2 && cols >= 2 && esTablaEstructuradaValida(estructura)) {
                    resultados.add(estructura)
                } else {
                    Log.d(TAG_UTILS, "    Estructura descartada: filas=${estructura.filas.size} columnas=$cols valida=${esTablaEstructuradaValida(estructura)}")
                }
            }
        }
    }

    Log.d(TAG_UTILS, "construirTablaDesdeTextoConCoordenadas: resultadosFinales=${resultados.size}")
    return resultados.sortedByDescending { it.filas.size * (it.filas.firstOrNull()?.size ?: 0) }
}

/** Detecta coordenadas Excel: letras de columna en fila 0, números de fila en columna 0. */
fun detectarCoordenadasExcel(filas: List<List<CeldaExcel>>): CoordenadasExcel {
    val letrasColumna = mutableMapOf<Int, String>()
    val numerosFila = mutableMapOf<Int, Int>()

    if (filas.isNotEmpty() && filas[0].isNotEmpty()) {
        for ((colIdx, celda) in filas[0].withIndex()) {
            val texto = celda.texto.uppercase()
            if (texto.matches(Regex("^[A-Z]{1,3}$"))) {
                letrasColumna[colIdx] = texto
            }
        }
    }

    if (filas.isNotEmpty()) {
        for ((filaIdx, fila) in filas.withIndex()) {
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

/** Asigna coordenadas Excel (columnaExcel, filaExcel) a cada celda de datos. */
fun asignarCoordenadasExcel(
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

    val numerosOrdenadas = numerosFila.entries.sortedBy { it.key }
    val usanCoordenadasFila = numerosOrdenadas.isNotEmpty() &&
            numerosOrdenadas.first().value == 1

    return filasCeldas.mapIndexed { filaIdx, fila ->
        fila.mapIndexed { colIdx, celda ->
            val texto = celda.texto.uppercase()

            if (letrasColumna.containsKey(colIdx) && letrasColumna[colIdx] == texto) {
                celda.copy(columnaExcel = letraAIndice(texto), filaExcel = 1)
            } else if (numerosFila.containsKey(filaIdx) && numerosFila[filaIdx]?.toString() == texto) {
                val colExcel = if (usanCoordenadasColumna) {
                    val cabecera = letrasOrdenadas.lastOrNull { it.key <= colIdx }
                    if (cabecera != null) letraAIndice(cabecera.value) + (colIdx - cabecera.key) else colIdx
                } else colIdx
                celda.copy(columnaExcel = colExcel, filaExcel = numerosFila[filaIdx]!!)
            } else {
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
                    val cabecera = numerosOrdenadas.lastOrNull { it.key <= filaIdx }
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

/** Ajusta la lista de posiciones de columna para que tenga exactamente `objetivo` elementos. */
fun ajustarNumeroColumnas(posiciones: List<Float>, objetivo: Int): List<Float> {
    if (posiciones.isEmpty()) return List(objetivo) { 0f }
    if (posiciones.size >= objetivo) return posiciones.take(objetivo)
    val resultado = posiciones.toMutableList()
    while (resultado.size < objetivo) {
        val ordenado = resultado.sorted()
        var maxGap = 0f
        var insertIdx = 1
        for (i in 1 until ordenado.size) {
            val gap = ordenado[i] - ordenado[i - 1]
            if (gap > maxGap) {
                maxGap = gap
                insertIdx = i
            }
        }
        if (maxGap <= 0) {
            resultado.add(ordenado.last() + 20f)
        } else {
            val nuevaPos = ((ordenado[insertIdx - 1] + ordenado[insertIdx]) / 2f).toFloat()
            resultado.add(insertIdx, nuevaPos)
        }
    }
    return resultado.sorted()
}

/** Detecta límites de columna globales agrupando centros X de palabras cercanas.
 *  Umbral de 12f para fusionar bordes en una misma línea de columna. Se mantiene para
 *  compatibilidad con tests existentes; internamente se usa detectarColumnasPorModa. */
fun detectarLimitesColumnaGlobal(filasPalabras: List<List<PalabraConCoordenadas>>): List<Float> {
    if (filasPalabras.isEmpty()) return emptyList()
    val todosX = mutableListOf<Float>()
    for (fila in filasPalabras) {
        for (p in fila) {
            todosX.add(p.centroX())
        }
    }
    return clusterizarX(todosX.sorted(), 12f)
}

/** Asigna cada palabra a una columna por rank: la i-ésima palabra ordenada por X va a la
 *  i-ésima columna. Mantiene la API existente para compatibilidad con ExportManager. */
fun asignarTextosAColumnas(
    filasPalabras: List<List<PalabraConCoordenadas>>,
    limitesColumna: List<Float>
): List<List<CeldaExcel>> {
    val numColumnas = limitesColumna.size
    if (numColumnas <= 0) return emptyList()

    return filasPalabras.map { row ->
        val celdas = Array(numColumnas) { CeldaExcel(texto = "", columnaExcel = null, filaExcel = null) }
        for (i in row.indices) {
            if (i < numColumnas) {
                val celdaActual = celdas[i]
                val nuevoTexto = if (celdaActual.texto.isNotEmpty()) {
                    "${celdaActual.texto} ${row[i].texto}"
                } else {
                    row[i].texto
                }
                celdas[i] = CeldaExcel(
                    texto = nuevoTexto,
                    columnaExcel = null,
                    filaExcel = null
                )
            } else {
                val ultima = celdas[numColumnas - 1]
                val nuevoTexto = if (ultima.texto.isNotEmpty()) {
                    "${ultima.texto} ${row[i].texto}"
                } else {
                    row[i].texto
                }
                celdas[numColumnas - 1] = CeldaExcel(
                    texto = nuevoTexto,
                    columnaExcel = null,
                    filaExcel = null
                )
            }
        }
        celdas.toList()
    }
}

/** Verifica que una estructura de tabla tenga coherencia mínima para ser una tabla real
 *  y no ruido de gráfico (ejes, leyenda, texto suelto).
 *  Criterios:
 *  1. El encabezado (fila 0) debe tener al menos 2 celdas con texto.
 *  2. Al menos el 50% de las filas de datos deben tener >= 2 celdas con texto.
 *  Esto descarta bloques como ejes de gráfico (filas con 1 número aislado) o leyendas. */
private fun esTablaEstructuradaValida(estructura: TableStructure): Boolean {
    val filas = estructura.filas
    if (filas.size < 2) return false

    val encabezadoCeldasLlenas = filas[0].count { it.texto.isNotEmpty() }
    if (encabezadoCeldasLlenas < 2) return false

    val filasDatos = filas.drop(1)
    if (filasDatos.isEmpty()) return false

    val filasConMultiplesCeldas = filasDatos.count { fila ->
        fila.count { it.texto.isNotEmpty() } >= 2
    }
    return filasConMultiplesCeldas * 2 >= filasDatos.size
}
