package com.MGP.escanercsv.integrity

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import java.security.MessageDigest

/**
 * Verifica que la app esté firmada con el certificado original de release.
 * Si el APK fue recompilado y reempaquetado con otra clave, la firma cambia.
 */
object AppSignatureVerifier {

    // SHA-256 del certificado de firma de release. Rellenar tras generar el keystore.
    // Mientras no se configure, no se bloquea en desarrollo.
    private const val FIRMA_ESPERADA_SHA256 =
        "TODO: insertar hash SHA-256 del certificado de firma de release"

    fun firmaValida(context: Context): Boolean {
        if (FIRMA_ESPERADA_SHA256 == "TODO: insertar hash SHA-256 del certificado de firma de release") {
            return true
        }
        return try {
            val info: PackageInfo = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            val firmas = info.signatures
            if (firmas == null || firmas.isEmpty()) return false
            firmas.any { cert ->
                val digest = MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
                digest.toHexString() == FIRMA_ESPERADA_SHA256
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
}
