package com.MGP.escanercsv

import com.google.mlkit.vision.text.Text
import com.MGP.escanercsv.tabla.TableDetector

/**
 * Construye un CSV a partir del resultado de OCR de ML Kit, reconstruyendo la
 * estructura de tabla a partir de las coordenadas boundingBox de cada palabra
 * (Element).
 *
 * Esta clase ahora delega la lógica de detección y construcción de tablas a
 * [TableDetector], que es reutilizable desde cualquier parte de la app
 * (cámara, galería, PDF, etc.).
 *
 * Estrategia:
 * 1. Detectar filas agrupando palabras por coordenada Y.
 * 2. Dentro de cada fila, agrupar palabras consecutivas en una misma celda
 *    si el gap horizontal es pequeño.
 * 3. Detectar coordenadas tipo Excel (letras de columna y números de fila).
 * 4. Generar CSV con CRLF y separador ";" (Excel en español).
 */
object CsvTableBuilder {

    private val detector = TableDetector.create()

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
        return detector.construirEstructuraSimple(result)
    }

    /**
     * Devuelve la estructura de tabla detectada con coordenadas de Excel para cada celda.
     * Detecta letras de columna (A, B, C...) y números de fila (1, 2, 3...) del margen
     * de Excel y las usa para posicionar cada celda de datos en su celda correcta del XLSX.
     */
    fun buildTableStructureConCoordenadas(result: Text): List<List<CeldaExcel>> {
        return detector.construirEstructura(result).filas.map { fila ->
            fila.map { c ->
                CeldaExcel(
                    texto = c.texto,
                    columnaExcel = c.columnaExcel,
                    filaExcel = c.filaExcel
                )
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
     * Detecta si el resultado de OCR parece una hoja de cálculo (Excel / LibreOffice Calc).
     * Busca letras de columna (A, B, ..., Z, AA, ...) en la parte superior y números de fila
     * (1, 2, 3, ...) en el lado izquierdo.
     */
    fun detectarHojaCalculo(resultado: Text): Boolean {
        return detector.esHojaDeCalculo(resultado)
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
}
