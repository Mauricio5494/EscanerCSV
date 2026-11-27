package com.MGP.escanercsv.cloud

import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.Result

/**
 * Cliente del servidor de escaneo en la nube.
 *
 * Sube una imagen a POST {baseUrl}/api/scan y parsea la respuesta JSON.
 * Todas las peticiones van en segundo plano (usa CountDownLatch para bloquear
 * el hilo llamador hasta obtener la respuesta).
 *
 * El servidor debe exponer el endpoint /api/scan (ver backend/app/main.py) y
 * autenticarse con la misma API_KEY compartida (encabezado Authorization: Bearer).
 */
class ScanService private constructor(
    private val baseUrl: String,
    private val apiKey: String,
) {

    companion object {
        @Volatile private var instancia: ScanService? = null

        fun get(baseUrl: String, apiKey: String): ScanService {
            return instancia ?: synchronized(this) {
                instancia ?: ScanService(baseUrl, apiKey).also { instancia = it }
            }
        }
    }

    /**
     * Sube [archivo] al servidor y devuelve las celdas detectadas.
     * Bloquea el hilo llamador hasta obtener la respuesta (máximo 60 segundos).
     * Debe llamarse desde un hilo de fondo.
     */
    fun escanearImagen(archivo: File): Result<CloudScanResponse> {
        val latch = CountDownLatch(1)
        var resultado: Result<CloudScanResponse>? = null

        java.lang.Thread hilo@ {
            val conexion: HttpURLConnection = try {
                val url = URL("$baseUrl/api/scan")
                url.openConnection() as HttpURLConnection
            } catch (e: Exception) {
                resultado = Result.failure<CloudScanResponse>(Exception("No se pudo crear la conexión: ${e.message}"))
                latch.countDown()
                return@hilo
            }

            try {
                conexion.requestMethod = "POST"
                conexion.doOutput = true
                conexion.useCaches = false
                conexion.addRequestProperty("Authorization", "Bearer $apiKey")
                conexion.addRequestProperty("Content-Type", "multipart/form-data; boundary=----EscalonCSVBoundary")
                conexion.connectTimeout = 15000
                conexion.readTimeout = 60000

                val boundary = "----EscalonCSVBoundary"
                val lineaFin = "\r\n"

                val salida: OutputStream = conexion.outputStream
                try {
                    // Parte del archivo
                    salida.write(("--$boundary$lineaFin").toByteArray())
                    salida.write("Content-Disposition: form-data; name=\"file\"; filename=\"${archivo.name}\"$lineaFin".toByteArray())
                    salida.write("Content-Type: image/jpeg$lineaFin$lineaFin".toByteArray())

                    archivo.inputStream().use { entrada ->
                        entrada.copyTo(salida)
                    }

                    salida.write(("$lineaFin--$boundary--$lineaFin").toByteArray())
                    salida.flush()
                } finally {
                    salida.close()
                }

                val codigo = conexion.responseCode
                val textoCuerpo = try {
                    conexion.getInputStream().bufferedReader().readText()
                } catch (e: Exception) {
                    try {
                        conexion.getErrorStream().bufferedReader().readText()
                    } catch (e2: Exception) {
                        ""
                    }
                }

                if (codigo !in 200..299) {
                    resultado = Result.failure<CloudScanResponse>(Exception("HTTP $codigo: $textoCuerpo"))
                } else {
                    try {
                        val parseado = parsearRespuesta(textoCuerpo)
                        resultado = Result.success<CloudScanResponse>(parseado)
                    } catch (e: Exception) {
                        resultado = Result.failure<CloudScanResponse>(Exception("Respuesta invalida del servidor: $textoCuerpo", e))
                    }
                }
            } catch (e: Exception) {
                resultado = Result.failure<CloudScanResponse>(e)
            } finally {
                conexion.disconnect()
                latch.countDown()
            }
        }.start()

        if (!latch.await(60, TimeUnit.SECONDS)) {
            return Result.failure<CloudScanResponse>(Exception("Tiempo de espera agotado"))
        }

        return resultado ?: Result.failure<CloudScanResponse>(Exception("Respuesta vacia del servidor"))
    }

    private fun parsearRespuesta(texto: String): CloudScanResponse {
        // Parser JSON minimalista: extrae celdas, paginas y proveedor
        val celdas = mutableListOf<CloudCell>()
        var paginas = 0
        var proveedor = "desconocido"

        // Buscar "celdas" array
        val indiceCeldas = texto.indexOf("\"celdas\"")
        if (indiceCeldas >= 0) {
            val inicioArray = texto.indexOf('[', indiceCeldas)
            val finArray = texto.indexOf(']', inicioArray)
            if (inicioArray >= 0 && finArray > inicioArray) {
                parsearCeldasArray(texto.substring(inicioArray + 1, finArray), celdas)
            }
        }

        // Buscar "paginas"
        val indicePaginas = texto.indexOf("\"paginas\"")
        if (indicePaginas >= 0) {
            val dosPuntos = texto.indexOf(':', indicePaginas)
            if (dosPuntos >= 0) {
                val valor = extraerNumero(texto, dosPuntos + 1)
                if (valor != null) paginas = valor.toInt()
            }
        }

        // Buscar "proveedor"
        val indiceProveedor = texto.indexOf("\"proveedor\"")
        if (indiceProveedor >= 0) {
            val dosPuntos = texto.indexOf(':', indiceProveedor)
            if (dosPuntos >= 0) {
                proveedor = extraerValorCadena(texto, dosPuntos + 1) ?: "desconocido"
            }
        }

        return CloudScanResponse(celdas, paginas, proveedor)
    }

    private fun parsearCeldasArray(contenido: String, celdas: MutableList<CloudCell>) {
        // Dividir por objetos { }
        var i = 0
        while (i < contenido.length) {
            val inicioObj = contenido.indexOf('{', i)
            if (inicioObj < 0) break
            val finObj = contenido.indexOf('}', inicioObj)
            if (finObj < 0) break

            val objStr = contenido.substring(inicioObj, finObj + 1)
            val celda = parsearCelda(objStr)
            if (celda != null) celdas.add(celda)

            i = finObj + 1
        }
    }

    private fun parsearCelda(obj: String): CloudCell? {
        var fila = 0
        var columna = 0
        var texto = ""
        var x = 0f
        var y = 0f
        var ancho = 0f
        var alto = 0f
        var confianza = 0f
        var pagina = 1

        extraerEntero(obj, "fila")?.let { fila = it }
        extraerEntero(obj, "columna")?.let { columna = it }
        extraerCadena(obj, "texto")?.let { texto = it }
        extraerFlotante(obj, "x")?.let { x = it }
        extraerFlotante(obj, "y")?.let { y = it }
        extraerFlotante(obj, "ancho")?.let { ancho = it }
        extraerFlotante(obj, "alto")?.let { alto = it }
        extraerFlotante(obj, "confianza")?.let { confianza = it }
        extraerEntero(obj, "pagina")?.let { pagina = it }

        return CloudCell(fila, columna, texto, x, y, ancho, alto, confianza, pagina)
    }

    private fun extraerEntero(obj: String, clave: String): Int? {
        val indice = obj.indexOf("\"$clave\"")
        if (indice < 0) return null
        val dosPuntos = obj.indexOf(':', indice)
        if (dosPuntos < 0) return null
        return extraerNumero(obj, dosPuntos + 1)?.toInt()
    }

    private fun extraerFlotante(obj: String, clave: String): Float? {
        val indice = obj.indexOf("\"$clave\"")
        if (indice < 0) return null
        val dosPuntos = obj.indexOf(':', indice)
        if (dosPuntos < 0) return null
        return extraerNumero(obj, dosPuntos + 1)?.toFloat()
    }

    private fun extraerCadena(obj: String, clave: String): String? {
        val indice = obj.indexOf("\"$clave\"")
        if (indice < 0) return null
        val dosPuntos = obj.indexOf(':', indice)
        if (dosPuntos < 0) return null
        return extraerValorCadena(obj, dosPuntos + 1)
    }

    private fun extraerNumero(texto: String, inicio: Int): String? {
        var i = inicio
        while (i < texto.length && texto[i] <= ' ') i++
        if (i >= texto.length) return null
        val signo = if (texto[i] == '-') { i++; true } else false
        val inicioNum = i
        while (i < texto.length && (texto[i].isDigit() || texto[i] == '.' || texto[i] == '-')) i++
        if (i == inicioNum) return null
        return texto.substring(inicioNum, i)
    }

    private fun extraerValorCadena(texto: String, inicio: Int): String? {
        var i = inicio
        while (i < texto.length && texto[i] <= ' ') i++
        if (i >= texto.length || texto[i] != '"') return null
        i++ // saltar comilla inicial
        val inicioCadena = i
        val sb = StringBuilder()
        while (i < texto.length) {
            val c = texto[i]
            if (c == '\\' && i + 1 < texto.length) {
                i++
                val siguiente = texto[i]
                when (siguiente) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(siguiente)
                }
            } else if (c == '"') {
                return sb.toString()
            } else {
                sb.append(c)
            }
            i++
        }
        return null
    }

}

/**
 * Reconstruye texto plano a partir de las celdas detectadas, agrupadas por pagina y fila,
 * y ordenadas por columna dentro de cada fila.
 */
fun CloudScanResponse.textoPlano(): String {
    val porPagina: Map<Int, List<CloudCell>> = celdas.groupBy { it.pagina }
    val lineas = mutableListOf<String>()
    for ((_, celdasPagina) in porPagina.entries.sortedBy { it.key }) {
        val porFila: Map<Int, List<CloudCell>> = celdasPagina.groupBy { it.fila }
        for ((_, celdasFila) in porFila.entries.sortedBy { it.key }) {
            val ordenadas = celdasFila.sortedBy { it.columna }
            val textos = ordenadas.map { it.texto }
            lineas.add(textos.joinToString(" "))
        }
    }
    return lineas.joinToString("\n")
}
