package com.MGP.escanercsv.integrity

import android.content.Context
import android.os.Debug

/**
 * Detecta si hay un depurador conectado o si la app es depurable.
 * En ese caso se bloquea el modo en línea (créditos de pago).
 */
object DebuggerDetector {

    fun depuradorConectado(): Boolean = Debug.isDebuggerConnected()

    fun appEsDepurable(context: Context): Boolean {
        return (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    fun modoPeligroso(context: Context): Boolean {
        return depuradorConectado() || appEsDepurable(context)
    }
}
