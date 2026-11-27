package com.MGP.escanercsv.integrity

import java.io.File

/**
 * Detección básica de editores de memoria (Cheat Engine, Game Guardian, Frida, Xposed).
 *
 * Inspecciona /proc en busca de procesos sospechosos y librerías nativas cargadas
 * en el propio proceso. Como todo lo local, es disuasión, no un blindaje.
 */
object MemoryEditorDetector {

    private val procesosSospechosos = listOf(
        "gameguardian", "gg", "cheatengine", "cheat engine",
        "sword", "lucky", "xmodgame", "sbgamehacker"
    )

    private val libsSospechosas = listOf(
        "libgadget.so", "libgameguardian.so", "libxposed.so",
        "libfrida.so", "libsubstrate.so", "libcydia.so"
    )

    fun detectar(): Boolean {
        return procesosSospechosos() || libsNativasSospechosas()
    }

    private fun procesosSospechosos(): Boolean {
        return try {
            File("/proc").listFiles()?.any { carpeta ->
                val nombre = carpeta.name
                if (nombre.all { it.isDigit() }) {
                    val cmdline = File("/proc/$nombre/cmdline").readText().lowercase()
                    procesosSospechosos.any { cmdline.contains(it) }
                } else {
                    false
                }
            } == true
        } catch (_: Exception) {
            false
        }
    }

    private fun libsNativasSospechosas(): Boolean {
        return try {
            File("/proc/self/maps").readLines().any { linea ->
                libsSospechosas.any { linea.contains(it) }
            }
        } catch (_: Exception) {
            false
        }
    }
}
