package com.MGP.escanercsv.ocr

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.util.Log
import java.util.concurrent.locks.ReentrantLock

private const val TAG = "OcrManager"

private const val PREF_OCR_ENGINE = "ocr_engine"
private const val ENGINE_MLKIT = "mlkit"
private const val ENGINE_TESSERACT = "tesseract"

/**
 * Gestor de motores de OCR. Actúa como singleton perezoso y delega el reconocimiento
 * al motor seleccionado por el usuario en la pantalla de Opciones (MLKit por defecto).
 *
 * Ciclo de vida:
 * - inicializar(): crea la instancia del motor seleccionado y llama inicializar().
 * - reconocer(): delega al motor activo (debe llamarse en hilo de fondo).
 * - liberar(): libera recursos nativos del motor (llamar en onDestroy de MainActivity).
 *
 * TessBaseAPI no es thread-safe, por tanto se usa un ReentrantLock para proteger
 * el acceso cuando el motor activo es Tesseract.
 */
class OcrManager private constructor(private val contexto: Context) {

    private val lock = ReentrantLock()
    private var motorActual: OcrEngine? = null
    private var nombreMotorActual: String? = null

    companion object {
        @Volatile private var instancia: OcrManager? = null

        fun get(contexto: Context): OcrManager {
            return instancia ?: synchronized(this) {
                instancia ?: OcrManager(contexto.applicationContext).also { instancia = it }
            }
        }
    }

    /**
     * Devuelve el nombre del motor configurado ("mlkit" o "tesseract").
     */
    fun obtenerNombreMotor(): String {
        val prefs: SharedPreferences = contexto.getSharedPreferences("escanercsv_prefs", Context.MODE_PRIVATE)
        return prefs.getString(PREF_OCR_ENGINE, ENGINE_MLKIT)!!
    }

    /**
     * Devuelve el nombre legible del motor activo para mostrar en la UI.
     */
    fun nombreMotorActivo(): String {
        return when (obtenerNombreMotor()) {
            ENGINE_TESSERACT -> "Tesseract (offline)"
            else -> "ML Kit (Google)"
        }
    }

    /**
     * Inicializa el motor seleccionado (crea instancia y llama inicializar()).
     * No hace nada si ya está inicializado con el mismo motor.
     */
    fun inicializarMotorSeleccionado() {
        val nombre = obtenerNombreMotor()
        if (nombreMotorActual == nombre && motorActual != null) return

        lock.lock()
        try {
            motorActual?.liberar()
            motorActual = when (nombre) {
                ENGINE_TESSERACT -> OcrTesseract(contexto)
                else -> OcrMlkit(contexto)
            }
            motorActual!!.inicializar()
            nombreMotorActual = nombre
            Log.d(TAG, "Motor OCR inicializado: $nombre")
        } finally {
            lock.unlock()
        }
    }

    /**
     * Reconoce texto de un bitmap usando el motor activo.
     * Debe ejecutarse en hilo de fondo (no bloquear UI).
     */
    fun reconocer(bitmap: Bitmap): OcrResult {
        lock.lock()
        try {
            if (motorActual == null) {
                inicializarMotorSeleccionado()
            }
            return motorActual!!.reconocer(bitmap)
        } finally {
            lock.unlock()
        }
    }

    /**
     * Libera recursos del motor activo. Llamar al destruir la actividad principal
     * o al cambiar el motor de OCR en Opciones.
     */
    fun liberar() {
        lock.lock()
        try {
            motorActual?.liberar()
            motorActual = null
            nombreMotorActual = null
        } finally {
            lock.unlock()
        }
    }

    /**
     * Indica si el motor activo está listo para reconocer.
     */
    val estaListo: Boolean
        get() = motorActual?.estaListo ?: false

    /**
     * Devuelve el objeto de resultado crudo del motor activo (Text de MLKit, o null si es Tesseract).
     */
    fun obtenerTextoRaw(): Any? = motorActual?.obtenerTextoRaw()
}
