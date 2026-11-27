package com.MGP.escanercsv.integrity

import android.content.Context
import java.io.File

/**
 * Detección básica de dispositivo con root.
 *
 * Nunca es definitiva (Magisk + Zygisk pueden ocultar root), pero sube el coste
 * del ataque frente a usuarios sin herramientas avanzadas.
 */
object RootDetector {

    private val suPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/system/sd/xbin/su",
        "/sbin/su",
        "/system/bin/.ext/.su"
    )

    private val rootPackages = listOf(
        "com.topjohnwu.magisk",
        "com.koushikdutta.superuser",
        "com.thirdparty.superuser",
        "eu.chainfire.supersu",
        "com.zachspong.temprootremove",
        "com.koushikdutta.rommanager"
    )

    fun esRoot(context: Context): Boolean {
        return rutasSuExisten() || paquetesRootInstalados(context) || buildEsDepuracion()
    }

    private fun rutasSuExisten(): Boolean = suPaths.any { File(it).exists() }

    private fun paquetesRootInstalados(context: Context): Boolean {
        return rootPackages.any { pkg ->
            try {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    private fun buildEsDepuracion(): Boolean {
        return android.os.Build.TYPE.contains("userdebug", ignoreCase = true) ||
            android.os.Build.TYPE.contains("eng", ignoreCase = true)
    }
}
