package com.MGP.escanercsv.cloud

/**
 * Respuesta del endpoint /api/scan del servidor de escaneo en la nube.
 * Es un contrato independiente del proveedor (Google Document AI, AWS Textract, etc.).
 */
data class CloudScanResponse(
    val celdas: List<CloudCell>,
    val paginas: Int,
    val proveedor: String = "google-document-ai"
)
