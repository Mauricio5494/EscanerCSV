package com.MGP.escanercsv

/**
 * Registro de una conversión (escaneo) guardada permanentemente en el historial.
 *
 * Cada vez que el usuario exporta a CSV/HTML/XLSX se crea un registro con metadatos
 * (fecha, formato, tamaño, ruta del archivo y una vista previa del texto) para que
 * el Historial tenga un peso real y se puedan consultar conversiones antiguas.
 */
data class HistorialRegistro(
    val id: String,
    val fecha: String,
    val fechaMillis: Long,
    val formato: String,       // "csv", "html", "xlsx"
    val nombreArchivo: String,
    val ruta: String,
    val tamanoBytes: Long,
    val textoPreview: String,  // primeras líneas del contenido, para mostrar en la lista
    val uriImagen: String? = null
)
