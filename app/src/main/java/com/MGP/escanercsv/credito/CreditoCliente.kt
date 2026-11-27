package com.MGP.escanercsv.credito

import android.content.Context
import android.provider.Settings
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Modelo de respuesta del endpoint /api/creditos/saldo.
 */
data class SaldoResponse(val androidId: String, val creditos: Int, val activo: Boolean)

/**
 * Modelo de respuesta del endpoint /api/creditos/descontar.
 */
data class DescontarResponse(val ok: Boolean, val creditosRestantes: Int, val mensaje: String)

/**
 * Modelo de respuesta del endpoint /api/creditos/activar.
 */
data class ActivarResponse(val ok: Boolean, val creditos: Int, val mensaje: String)

/**
 * Resultado de una llamada al servidor de créditos.
 */
sealed class CreditoResult<T> {
    data class Ok<T>(val data: T) : CreditoResult<T>()
    data class Error(val mensaje: String, val esRed: Boolean) : CreditoResult<Nothing>()
}

/**
 * Cliente REST hacia el servidor de créditos (FastAPI + MySQL en la laptop del usuario).
 *
 * Usa HttpURLConnection (estándar de Java) sin dependencias externas de red ni JSON.
 * Todas las peticiones van en segundo plano (Dispatchers.IO) con timeouts y
 * reintentos con backoff exponencial.
 */
class CreditoCliente private constructor(
    private val baseUrl: String,
    private val apiKey: String,
) {

    companion object {
        @Volatile private var globalInstance: CreditoCliente? = null

        fun get(context: Context, baseUrl: String, apiKey: String): CreditoCliente {
            return globalInstance ?: synchronized(this) {
                globalInstance ?: CreditoCliente(baseUrl, apiKey).also { globalInstance = it }
            }
        }

        /** Identificador estable del dispositivo (usado como clave de créditos en el servidor). */
        fun obtenerAndroidId(context: Context): String {
            return Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ANDROID_ID
            ) ?: "desconocido"
        }
    }

    suspend fun obtenerSaldo(androidId: String): CreditoResult<SaldoResponse> =
        ejecutar("POST", "/api/creditos/saldo", mapOf("android_id" to androidId)) { resp ->
            SaldoResponse(
                resp["android_id"] as String,
                (resp["creditos"] as Number).toInt(),
                resp["activo"] as Boolean
            )
        }

    suspend fun descontarCredito(androidId: String): CreditoResult<DescontarResponse> =
        ejecutar("POST", "/api/creditos/descontar", mapOf("android_id" to androidId)) { resp ->
            DescontarResponse(
                resp["ok"] as Boolean,
                (resp["creditosRestantes"] as Number).toInt(),
                resp["mensaje"] as String
            )
        }

    suspend fun activarCreditos(
        androidId: String,
        codigo: String,
        firma: String
    ): CreditoResult<ActivarResponse> =
        ejecutar(
            "POST", "/api/creditos/activar",
            mapOf("android_id" to androidId, "codigo" to codigo, "firma" to firma)
        ) { resp ->
            ActivarResponse(
                resp["ok"] as Boolean,
                (resp["creditos"] as Number).toInt(),
                resp["mensaje"] as String
            )
        }

    private suspend fun <T> ejecutar(
        metodo: String,
        path: String,
        body: Map<String, Any>,
        mapear: (Map<String, Any?>) -> T
    ): CreditoResult<T> = withContext(Dispatchers.IO) {
        val intentoMaximo = 3
        for (intento in 1..intentoMaximo) {
            val parcial: CreditoResult<*> = try {
                val json = jsonDe(body)
                val url = URL("$baseUrl$path")
                val conexion = url.openConnection() as HttpURLConnection
                conexion.requestMethod = metodo
                conexion.doOutput = true
                conexion.connectTimeout = 10000
                conexion.readTimeout = 30000
                conexion.setRequestProperty("Authorization", "Bearer $apiKey")
                conexion.setRequestProperty("Content-Type", "application/json")
                conexion.outputStream.writer().write(json)
                conexion.outputStream.writer().flush()
                conexion.outputStream.close()

                val codigoRespuesta = conexion.responseCode
                val cuerpo = leerRespuesta(conexion)

                if (codigoRespuesta != 200) {
                    when (codigoRespuesta) {
                        429, 500, 502, 503, 504 -> {
                            CreditoResult.Error("Servidor ocupado, reintentando…", true)
                        }
                        else -> CreditoResult.Error("Error del servidor ($codigoRespuesta)", false)
                    }
                } else {
                    val resultadoMap = parsearJsonSimple(cuerpo)
                    if (resultadoMap == null || resultadoMap.isEmpty()) {
                        CreditoResult.Error("Respuesta vacía del servidor", false)
                    } else {
                        CreditoResult.Ok(mapear(resultadoMap) as Any)
                    }
                }
            } catch (e: java.net.SocketTimeoutException) {
                CreditoResult.Error("Tiempo de espera agotado", true)
            } catch (e: java.io.IOException) {
                CreditoResult.Error("Sin conexión al servidor", true)
            } catch (e: Exception) {
                CreditoResult.Error("Respuesta inválida del servidor", false)
            }

            when {
                parcial is CreditoResult.Ok<*> -> {
                    return@withContext (parcial as CreditoResult<T>)
                }
                parcial is CreditoResult.Error -> {
                    if (!parcial.esRed || intento >= intentoMaximo) {
                        return@withContext (parcial as CreditoResult<T>)
                    }
                    delay((1 shl intento) * 1000L)
                }
            }
        }
        return@withContext CreditoResult.Error("Error desconocido", true) as CreditoResult<T>
    }

    /** Convierte un mapa a JSON simple (sin dependencias externas). */
    private fun jsonDe(body: Map<String, Any>): String {
        return body.entries.joinToString(",") { (k, v) ->
            "\"${escapeJson(k)}\":\"${escapeJson(v.toString())}\""
        }.let { "{$it}" }
    }

    private fun escapeJson(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

    /** Lee la respuesta HTTP como string y cierra la conexión. */
    private fun leerRespuesta(conexion: HttpURLConnection): String {
        return try {
            val inputStream = if (conexion.responseCode >= 400) {
                conexion.errorStream
            } else {
                conexion.inputStream
            }
            inputStream?.bufferedReader()?.readText() ?: ""
        } finally {
            conexion.disconnect()
        }
    }

    /** Parsea JSON simple de pares clave-valor en el nivel superior. */
    private fun parsearJsonSimple(json: String): Map<String, Any?>? {
        return try {
            val recortado = json.trim()
            if (!recortado.startsWith("{") || !recortado.endsWith("}")) return null
            val interior = recortado.substring(1, recortado.length - 1)
            if (interior.isBlank()) return mutableMapOf()
            val mapa = mutableMapOf<String, Any?>()
            var indice = 0
            while (indice < interior.length) {
                // Leer clave entre comillas
                if (interior[indice] != '"') return null
                var finClave = interior.indexOf('"', indice + 1)
                if (finClave < 0) return null
                val clave = interior.substring(indice + 1, finClave)
                // Buscar dos puntos
                var pos = interior.indexOf(':', finClave + 1)
                if (pos < 0) return null
                pos++
                // Saltar espacios
                while (pos < interior.length && interior[pos] == ' ') pos++
                // Leer valor
                val valor = leerValorJson(interior, pos)
                mapa[clave] = valor.valor
                indice = valor.finIndice
                // Saltar coma y espacios
                while (indice < interior.length && interior[indice] == ' ') indice++
                if (indice < interior.length && interior[indice] == ',') indice++
            }
            mapa
        } catch (_: Exception) {
            null
        }
    }

    private data class ValorJson(val valor: Any?, val finIndice: Int)

    private fun leerValorJson(json: String, inicio: Int): ValorJson =
        when (json[inicio]) {
            '"' -> {
                // String entre comillas
                var fin = inicio + 1
                var sb = StringBuilder()
                while (fin < json.length) {
                    val c = json[fin]
                    if (c == '\\' && fin + 1 < json.length) {
                        sb.append(json[fin + 1])
                        fin += 2
                    } else if (c == '"') {
                        break
                    } else {
                        sb.append(c)
                        fin++
                    }
                }
                ValorJson(sb.toString(), fin + 1)
            }
            't' -> {
                if (inicio + 4 <= json.length && json.substring(inicio, inicio + 4) == "true") {
                    ValorJson(true, inicio + 4)
                } else {
                    ValorJson(null, inicio)
                }
            }
            'f' -> {
                if (inicio + 5 <= json.length && json.substring(inicio, inicio + 5) == "false") {
                    ValorJson(false, inicio + 5)
                } else {
                    ValorJson(null, inicio)
                }
            }
            'n' -> {
                if (inicio + 4 <= json.length && json.substring(inicio, inicio + 4) == "null") {
                    ValorJson(null, inicio + 4)
                } else {
                    ValorJson(null, inicio)
                }
            }
            else -> {
                // Número: entero si no tiene punto decimal ni exponente, Double en otro caso
                var fin = inicio
                while (fin < json.length && (json[fin].isDigit() || json[fin] == '.' || json[fin] == '-' || json[fin] == 'e' || json[fin] == 'E' || json[fin] == '+')) fin++
                val numStr = json.substring(inicio, fin)
                val esEntero = numStr.all { it.isDigit() || it == '-' }
                ValorJson(if (esEntero) numStr.toInt() else numStr.toDouble(), fin)
            }
        }
}
