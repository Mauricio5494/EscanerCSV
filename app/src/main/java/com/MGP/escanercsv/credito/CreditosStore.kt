package com.MGP.escanercsv.credito

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.io.StringReader
import kotlin.text.Charsets
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Almacén de créditos en el dispositivo.
 *
 * - Cifra el estado con EncryptedSharedPreferences (Android Keystore, AES-256-GCM).
 * - Firma el JSON con HMAC-SHA256 para detectar manipulaciones.
 * - Guarda un respaldo redundante en un archivo privado de la app.
 *
 * Nota: sin un servidor propio ninguna protección local es infalible frente a un
 * usuario con root. Este almacén sube el coste del ataque (disuasión) y protege
 * frente a manipulaciones casuales.
 */
object CreditosStore {

    private const val PREFS_NAME = "escanercsv_credits"
    private const val KEY_JSON = "credits_json"
    private const val KEY_HMAC = "credits_hmac"
    private const val BACKUP_FILE_NAME = "creditos.dat"

    // Clave HMAC ofuscada en fragmentos para no escribirla completa en texto plano.
    private val hmacKey: SecretKeySpec by lazy {
        val clave = listOf("escaner", "cred", "itos", "2026").joinToString("")
        SecretKeySpec(clave.toByteArray(Charsets.UTF_8), "HmacSHA256")
    }

    data class CreditosState(
        val nube: Int,
        val version: Long = 1,
        val timestamp: Long = System.currentTimeMillis()
    )

    private lateinit var prefs: SharedPreferences
    private lateinit var context: Context

    fun init(ctx: Context) {
        context = ctx.applicationContext
        prefs = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /** Guarda el estado cifrado + firma HMAC + respaldo en archivo privado. */
    fun guardar(state: CreditosState) {
        val json = estadoATexto(state)
        val hmacVal = hmacSha256(json)
        prefs.edit()
            .putString(KEY_JSON, json)
            .putString(KEY_HMAC, hmacVal)
            .apply()
        // Respaldo redundante en archivo privado de la app.
        val archivo = File(context.filesDir, BACKUP_FILE_NAME)
        archivo.outputStream().use { out ->
            out.write(("${json}|${hmacVal}").toByteArray(Charsets.UTF_8))
        }
    }

    /**
     * Lee el estado y valida su integridad. Devuelve null si fue manipulado o
     * si no hay estado guardado.
     */
    fun leer(): CreditosState? {
        val json = prefs.getString(KEY_JSON, null) ?: return leerDesdeRespaldo()
        val hmacGuardado = prefs.getString(KEY_HMAC, null) ?: return null
        if (!constantesIguales(hmacSha256(json), hmacGuardado)) {
            return leerDesdeRespaldo()
        }
        return textoAEstado(json)
    }

    /** Devuelve el saldo de créditos en la nube (0 si no hay estado válido). */
    fun obtenerSaldoNube(): Int = leer()?.nube ?: 0

    private fun leerDesdeRespaldo(): CreditosState? {
        return try {
            val archivo = File(context.filesDir, BACKUP_FILE_NAME)
            if (!archivo.exists()) return null
            val texto = String(archivo.readBytes(), Charsets.UTF_8)
            val indice = texto.lastIndexOf('|')
            if (indice <= 0) return null
            val json = texto.substring(0, indice)
            val hmacVal = texto.substring(indice + 1)
            if (!constantesIguales(hmacSha256(json), hmacVal)) return null
            textoAEstado(json)
        } catch (_: Exception) {
            null
        }
    }

    private fun hmacSha256(data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Comparación en tiempo constante para evitar ataques de temporización. */
    private fun constantesIguales(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var resultado = 0
        for (i in a.indices) {
            resultado = resultado.or(a.codePointAt(i) xor b.codePointAt(i))
        }
        return resultado == 0
    }

    // --- Serialización simple sin Gson ni JsonReader ---

    private fun estadoATexto(state: CreditosState): String {
        return "{\"nube\":${state.nube},\"version\":${state.version},\"timestamp\":${state.timestamp}}"
    }

    private fun textoAEstado(json: String): CreditosState? {
        return try {
            var nube = 0
            var version = 1L
            var timestamp = System.currentTimeMillis()

            // Buscar "nube":<valor>
            val claveNube = "\"nube\":"
            val idxNube = json.indexOf(claveNube)
            if (idxNube >= 0) {
                val inicio = idxNube + claveNube.length
                val fin = buscarFinValor(json, inicio)
                nube = json.substring(inicio, fin).toInt()
            }

            // Buscar "version":<valor>
            val claveVersion = "\"version\":"
            val idxVersion = json.indexOf(claveVersion)
            if (idxVersion >= 0) {
                val inicio = idxVersion + claveVersion.length
                val fin = buscarFinValor(json, inicio)
                version = json.substring(inicio, fin).toLong()
            }

            // Buscar "timestamp":<valor>
            val claveTimestamp = "\"timestamp\":"
            val idxTimestamp = json.indexOf(claveTimestamp)
            if (idxTimestamp >= 0) {
                val inicio = idxTimestamp + claveTimestamp.length
                val fin = buscarFinValor(json, inicio)
                timestamp = json.substring(inicio, fin).toLong()
            }

            CreditosState(nube = nube, version = version, timestamp = timestamp)
        } catch (_: Exception) {
            null
        }
    }

    /** Encuentra el final de un valor numérico en JSON (coma, llave o fin de string). */
    private fun buscarFinValor(json: String, inicio: Int): Int {
        var pos = inicio
        while (pos < json.length && (json[pos].isDigit() || json[pos] == '-' || json[pos] == '.')) pos++
        return pos
    }
}
