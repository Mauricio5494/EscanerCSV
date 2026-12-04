package com.MGP.escanercsv.pdf

import com.MGP.escanercsv.tabla.TableDetector
import com.MGP.escanercsv.tabla.TableDetector.CeldaExcel
import com.MGP.escanercsv.tabla.TableDetector.CoordenadasExcel
import com.MGP.escanercsv.tabla.TableDetector.TableStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTableUtilsTest {

    private fun texto(texto: String, x: Float, y: Float, ancho: Float = 20f, alto: Float = 10f) =
        TextoConCoordenadas(texto, x, y, ancho, alto)

    private fun palabra(texto: String, x: Float, y: Float, ancho: Float = 20f, alto: Float = 10f) =
        PalabraConCoordenadas(texto, x, y, ancho, alto)

    private fun celda(texto: String, col: Int? = null, fila: Int? = null) =
        CeldaExcel(texto, col, fila)

    @Test
    fun `agruparEnFilas agrupa textos con Y similar en la misma fila`() {
        val textos = listOf(
            texto("A", 10f, 100f),
            texto("B", 40f, 102f), // misma fila (diff 2 < 3)
            texto("C", 10f, 120f), // nueva fila (diff 20 >= 3)
            texto("D", 40f, 121f)
        )
        val filas = agruparEnFilas(textos)
        assertEquals(2, filas.size)
        assertEquals(2, filas[0].size)
        assertEquals(2, filas[1].size)
        assertEquals("A", filas[0][0].texto)
        assertEquals("B", filas[0][1].texto)
        assertEquals("C", filas[1][0].texto)
        assertEquals("D", filas[1][1].texto)
    }

    @Test
    fun `agruparEnFilas ordena cada fila por X`() {
        val textos = listOf(
            texto("B", 40f, 100f),
            texto("A", 10f, 100f)
        )
        val filas = agruparEnFilas(textos)
        assertEquals(1, filas.size)
        assertEquals("A", filas[0][0].texto)
        assertEquals("B", filas[0][1].texto)
    }

    @Test
    fun `detectarLimitesColumnaGlobal fusiona bordes cercanos`() {
        val fila = listOf(
            palabra("A", 10f, 100f),
            palabra("B", 12f, 100f),   // centroX 22 cercano a 20 (diff 2 <= 12), se fusiona en promedio 21
            palabra("C", 50f, 100f)    // centroX 70 lejano (diff 48 > 12), nuevo límite
        )
        val límites = detectarLimitesColumnaGlobal(listOf(fila))
        // Centros X: 20, 22, 60. Cluster [20,22] -> 21. Cluster [60] -> 60.
        // Resultado: [21, 60]
        assertEquals(listOf(21f, 60f), límites)
    }

    @Test
    fun `detectarLimitesColumnaGlobal separa bordes lejanos`() {
        val fila = listOf(
            palabra("A", 10f, 100f),
            palabra("B", 50f, 100f)   // centroX 60 lejano (diff 40 > 12)
        )
        val límites = detectarLimitesColumnaGlobal(listOf(fila))
        // Centros X: 20, 60. Dos clusters separados.
        // Resultado: [20, 60]
        assertEquals(listOf(20f, 60f), límites)
    }

    @Test
    fun `asignarTextosAColumnas asigna cada palabra a su columna por borde izquierdo`() {
        val límites = listOf(0f, 100f, 200f) // 3 posiciones de columna
        val filas = listOf(
            listOf(
                palabra("A", 10f, 100f),   // centroX 20 -> más cercano a 0 -> col 0
                palabra("B", 90f, 100f),   // centroX 100 -> más cercano a 100 -> col 1
                palabra("C", 190f, 100f)   // centroX 200 -> más cercano a 200 -> col 2
            )
        )
        val resultado = asignarTextosAColumnas(filas, límites)
        assertEquals(1, resultado.size)
        assertEquals(3, resultado[0].size)
        assertEquals("A", resultado[0][0].texto)
        assertEquals("B", resultado[0][1].texto)
        assertEquals("C", resultado[0][2].texto)
    }

    @Test
    fun `asignarTextosAColumnas rellena celdas vacías`() {
        val límites = listOf(0f, 100f, 200f) // 3 posiciones de columna
        val filas = listOf(
            listOf(
                palabra("A", 10f, 100f) // solo col 0
            )
        )
        val resultado = asignarTextosAColumnas(filas, límites)
        assertEquals(3, resultado[0].size)
        assertEquals("A", resultado[0][0].texto)
        assertEquals("", resultado[0][1].texto)
        assertEquals("", resultado[0][2].texto)
    }

    @Test
    fun `detectarCoordenadasExcel detecta letras de columna en fila 0`() {
        val filas = listOf(
            listOf(celda("A"), celda("B"), celda("C")),
            listOf(celda("1"), celda("2"), celda("3"))
        )
        val coords = detectarCoordenadasExcel(filas)
        assertEquals(mapOf(0 to "A", 1 to "B", 2 to "C"), coords.letrasColumna)
    }

    @Test
    fun `detectarCoordenadasExcel detecta números de fila en columna 0`() {
        val filas = listOf(
            listOf(celda("A"), celda("B")),
            listOf(celda("1"), celda("x")),
            listOf(celda("2"), celda("y"))
        )
        val coords = detectarCoordenadasExcel(filas)
        assertEquals(mapOf(1 to 1, 2 to 2), coords.numerosFila)
    }

    @Test
    fun `asignarCoordenadasExcel asigna columna y fila a celdas de datos`() {
        val letrasColumna = mapOf(0 to "A", 1 to "B", 2 to "C")
        val numerosFila = mapOf(1 to 1, 2 to 2) // fila 1 tiene número 1, fila 2 tiene número 2
        val coordenadas = CoordenadasExcel(letrasColumna, numerosFila)

        val filas = listOf(
            listOf(celda("A"), celda("B"), celda("C")), // fila 0: cabecera
            listOf(celda("1"), celda("10"), celda("20")), // fila 1: número de fila 1
            listOf(celda("2"), celda("30"), celda("40"))  // fila 2: número de fila 2
        )
        val resultado = asignarCoordenadasExcel(filas, coordenadas)

        // Fila 0 (cabecera): letras A, B, C -> columna 0,1,2 ; filaExcel = 1
        assertEquals(0, resultado[0][0].columnaExcel)
        assertEquals(1, resultado[0][0].filaExcel)
        assertEquals(1, resultado[0][1].columnaExcel)
        assertEquals(1, resultado[0][1].filaExcel)
        assertEquals(2, resultado[0][2].columnaExcel)
        assertEquals(1, resultado[0][2].filaExcel)

        // Fila 1: número de fila "1" en col 0 -> columnaExcel=0, filaExcel=1
        assertEquals(0, resultado[1][0].columnaExcel)
        assertEquals(1, resultado[1][0].filaExcel)
        // Fila 1, col 1: "10" hereda de cabecera B -> columnaExcel=1, filaExcel=1
        assertEquals(1, resultado[1][1].columnaExcel)
        assertEquals(1, resultado[1][1].filaExcel)
        // Fila 1, col 2: "20" hereda de cabecera C -> columnaExcel=2, filaExcel=1
        assertEquals(2, resultado[1][2].columnaExcel)
        assertEquals(1, resultado[1][2].filaExcel)

        // Fila 2: número de fila "2" en col 0 -> columnaExcel=0, filaExcel=2
        assertEquals(0, resultado[2][0].columnaExcel)
        assertEquals(2, resultado[2][0].filaExcel)
        // Fila 2, col 1: "30" hereda de B -> columnaExcel=1, filaExcel=2
        assertEquals(1, resultado[2][1].columnaExcel)
        assertEquals(2, resultado[2][1].filaExcel)
    }

    @Test
    fun `construirTablaDesdeTextoConCoordenadas produce TableStructure con coordenadas`() {
        val textos = listOf(
            texto("A", 10f, 100f, 20f),
            texto("B", 35f, 100f, 20f), // centro 45, entre 30 y 55 -> col 1
            texto("1", 10f, 105f, 20f),
            texto("x", 35f, 105f, 20f),
            texto("2", 10f, 110f, 20f),
            texto("y", 35f, 110f, 20f)
        )
        val tablas = construirTablaDesdeTextoConCoordenadas(textos)
        assertTrue(tablas.isNotEmpty())
        val tabla = tablas[0]
        assertEquals(3, tabla.filas.size) // 3 filas
        assertEquals(2, tabla.filas[0].size) // 2 columnas
    }

    @Test
    fun `celda vacía tiene texto vacío`() {
        val c = celda("")
        assertEquals("", c.texto)
        assertNull(c.columnaExcel)
        assertNull(c.filaExcel)
    }

    @Test
    fun `aglutinarEnPalabras une fragmentos con gap X menor o igual al umbral`() {
        val fila = listOf(
            texto("H", 10f, 100f, 8f),
            texto("o", 18f, 100f, 8f), // gap 0 -> misma palabra
            texto("l", 26f, 100f, 8f), // gap 0 -> misma palabra
            texto("a", 34f, 100f, 8f)  // gap 0 -> misma palabra
        )
        val palabras = aglutinarEnPalabras(fila)
        assertEquals(1, palabras.size)
        assertEquals("Hola", palabras[0].texto)
    }

    @Test
    fun `aglutinarEnPalabras separa fragmentos con gap X mayor al umbral`() {
        val fila = listOf(
            texto("Hola", 10f, 100f, 20f), // finX = 30
            texto("mundo", 35f, 100f, 20f) // gap 5 > 2 -> nueva palabra
        )
        val palabras = aglutinarEnPalabras(fila)
        assertEquals(2, palabras.size)
        assertEquals("Hola", palabras[0].texto)
        assertEquals("mundo", palabras[1].texto)
    }

    @Test
    fun `aglutinarEnPalabras con un solo Fragmento produce una palabra`() {
        val fila = listOf(texto("Solo", 10f, 100f, 20f))
        val palabras = aglutinarEnPalabras(fila)
        assertEquals(1, palabras.size)
        assertEquals("Solo", palabras[0].texto)
    }

    @Test
    fun `aglutinarEnPalabras con fila vacía produce lista vacía`() {
        val palabras = aglutinarEnPalabras(emptyList())
        assertEquals(0, palabras.size)
    }
}
