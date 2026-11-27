package com.MGP.escanercsv

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AlertDialog

/**
 * Muestra un changelog la primera vez que se abre la app tras una actualización.
 * El changelog se guarda en SharedPreferences y solo se muestra una vez por versión.
 *
 * Los cambios se acumulan por version con separadores visuales para que el usuario
 * vea el historial completo de lo que se ha ido agregando en cada release.
 */
object ChangelogManager {

    private const val PREFS_NAME = "escaner_csv_prefs"
    private const val KEY_LAST_SHOWN_VERSION = "changelog_last_shown_version"

    private val currentVersion = "v0.0.3b-3"

    private val changelogText = """
        ========================================
        Historial de versiones de EscanerCSV
        ========================================

        ----- v0.0.1 -----
        • Version inicial: captura de camara y seleccion de galeria.
        • OCR con Google ML Kit (texto simple).
        • Exportacion a CSV basico.
        • Pantalla de Inicio, Camara, Galeria, Historial y Opciones.

        ----- v0.0.2 -----
        • Pantalla de recorte (CropActivity) con zoom, pan y regla de tercios.
        • Manijas de esquina y bordes para ajustar el area de recorte.
        • Mensajes de error en messagebox (AlertDialog) en lugar de Toast.
        • Registro automatico de dispositivo en servidor de creditos.
        • Modo nube deshabilitado por defecto (Próximamente).
        • Exportacion a XLSX con Apache POI.
        • Boton de donacion PayPal en Inicio.
        • UI modernizada con MaterialButton y MaterialCardView.

        ----- v0.0.3 -----
        • Historial de escaneos con peso real: cada exportacion se guarda
          permanentemente como archivo de volcado (CSV/HTML/XLSX).
        • Indice JSON de registros con fecha, formato, tamano y vista previa.
        • Limite automatico de almacenamiento basado en el espacio libre
          de ROM del telefono (5% del espacio libre, entre 10 MB y 200 MB).
        • Borrado automatico de registros mas antiguos al superar el limite.
        • Boton para borrar todo el historial y resumen de espacio usado.
        • Historial quitado del menu inferior (se accede desde Inicio).
        • Camara y Galeria simplificadas (solo puente al recorte y resultados).
        • Version actualizada a v0.0.3b.

        ----- v0.0.3b-2 -----
        • Pantalla de recorte (CropActivity) reescrita desde cero para igualar
          la referencia de CamScanner: fondo negro, recuadro de recorte,
          manijas circulares teal en esquinas y rectangulares en bordes,
          barra de 4 botones rapidos (Izquierda / Derecha / Auto / Todo),
          barra inferior con cruz y tick separados por separador vertical,
          lupa al arrastrar, zoom por pellizco, pan y doble tap para resetear.
        • Compatibilidad vertical y horizontal en la pantalla de recorte.
        • Precision de grabbers corregida: se captura el offset del toque
          inicial para evitar que el recorte salte al arrastrar.
        • Dialogo "Guardar como..." para CSV: el usuario elige donde guardar
          el archivo en lugar de guardarlo automaticamente en la app.
        • Cada CSV guardado se registra en el historial persistente.
        • Version actualizada a v0.0.3b-2.

        ----- v0.0.3b-3 -----
        • Localizacion de la app en Espanol e Ingles.
        • Selector de idioma en la pantalla de Opciones.
        • Cambio de idioma en tiempo de ejecucion con reinicio de pantalla.
        • Version actualizada a v0.0.3b-3.

        ----- Próximas mejoras -----
        • Infraestructura de nube completa (billing, creditos, activacion).
        • Soporte para más idiomas en OCR.
        • Corrección de colores HTML.
    """.trimIndent()

    /**
     * Muestra el changelog si es la primera vez que se ejecuta esta versión.
     * Llama este método desde MainActivity en onCreate.
     */
    fun mostrarSiEsNuevo(contexto: Context, onDismiss: () -> Unit) {
        val prefs: SharedPreferences = contexto.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ultimaVersionMostrada = prefs.getString(KEY_LAST_SHOWN_VERSION, null)

        if (ultimaVersionMostrada != currentVersion) {
            AlertDialog.Builder(contexto)
                .setTitle(contexto.getString(R.string.changelog_titulo, currentVersion))
                .setMessage(changelogText)
                .setCancelable(false)
                .setPositiveButton(R.string.changelog_positivo) { _, _ ->
                    val editor = prefs.edit()
                    editor.putString(KEY_LAST_SHOWN_VERSION, currentVersion)
                    editor.apply()
                    onDismiss()
                }
                .show()
        } else {
            onDismiss()
        }
    }
}
