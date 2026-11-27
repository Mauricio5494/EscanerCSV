package com.MGP.escanercsv.ocr

import android.graphics.Bitmap

/**
 * Resultado común de OCR, independientemente del motor usado.
 *
 * texto: texto reconocido completo (puede estar vacío si no se detectó nada).
 * bloques: lista opcional de bloques con coordenadas boundingBox.
 *          MLKit los proporciona nativamente; Tesseract puede devolverlos vía HOCR
 *          pero por simplicidad en esta versión se deja como null y se hace fallback
 *          por líneas en CsvTableBuilder (degradación aceptable en motor secundario).
 */
data class OcrResult(
    val texto: String,
    val bloques: List<OcrBloque>? = null
)

data class OcrBloque(
    val texto: String,
    val izquierda: Int,
    val superior: Int,
    val derecha: Int,
    val inferior: Int
)

/**
 * Interfaz común para motores de OCR. Permite intercambiar MLKit y Tesseract
 * sin cambiar el código de los fragmentos que invocan el reconocimiento.
 */
interface OcrEngine {

    /**
     * Nombre legible del motor (para mostrar en la UI).
     */
    val nombre: String

    /**
     * Inicializa el motor (carga modelos, etc.). Puede ser costoso; se llama una sola vez.
     * Lanza excepción si no se puede inicializar.
     */
    fun inicializar()

    /**
     * Reconoce texto de un bitmap. Debe ejecutarse en hilo de fondo (no bloquear UI).
     */
    fun reconocer(bitmap: Bitmap): OcrResult

    /**
     * Libera recursos nativos del motor. Se llama al destruir la actividad.
     */
    fun liberar()

    /**
     * Indica si el motor está listo para reconocer.
     */
    val estaListo: Boolean

    /**
     * Devuelve el objeto de resultado crudo del motor, si lo tiene.
     * MLKit devuelve el objeto com.google.mlkit.vision.text.Text con coordenadas de palabra.
     * Tesseract no tiene equivalente, devuelve null.
     * Los fragmentos pueden usar esto para pasar el Text de MLKit a ExportManager
     * y generar CSV/HTML/XLSX con estructura de tabla.
     */
    fun obtenerTextoRaw(): Any? = null
}
