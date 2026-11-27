package com.MGP.escanercsv

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileReader
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.text.Charsets

/**
 * Gestiona el historial persistente de conversiones (escaneos exportados).
 *
 * Características:
 * - Cada exportación (CSV/HTML/XLSX) se guarda como archivo permanente en el
 *   directorio de documentos de la app, junto con una entrada en un índice JSON.
 * - Respeta un límite de almacenamiento basado en el espacio disponible en ROM
 *   (por defecto el 5% del espacio libre, con piso de 10 MB y techo de 200 MB).
 * - Cuando se supera el límite, elimina automáticamente los registros más
 *   antiguos para no llenar la memoria del teléfono.
 */
class HistorialManager(private val contexto: Context) {

    companion object {
        private const val DIRECTORIO_RAIZ = "EscanerCSV"
        private const val ARCHIVO_INDICE = "indice_historial.json"
        private const val LIMITE_PORCENTAJE_ROM = 0.05  // 5% del espacio libre
        private const val LIMITE_MINIMO_BYTES = 10L * 1024 * 1024  // 10 MB
        private const val LIMITE_MAXIMO_BYTES = 200L * 1024 * 1024  // 200 MB
    }

    private val directorioHistorial: File
    private val archivoIndice: File
    private val gson = Gson()

    init {
        val raiz = contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        directorioHistorial = File(raiz, DIRECTORIO_RAIZ)
        if (!directorioHistorial.exists()) {
            directorioHistorial.mkdirs()
        }
        archivoIndice = File(directorioHistorial, ARCHIVO_INDICE)
    }

    /** Espacio libre disponible en la partición de datos (ROM del teléfono). */
    private fun espacioLibreRom(): Long {
        val directorio = contexto.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)!!
        val stat = StatFs(directorio.absolutePath)
        return stat.blockSizeLong * stat.availableBlocksLong
    }

    /**
     * Calcula el límite máximo de bytes que el historial puede ocupar en ROM.
     * Es el 5% del espacio libre, acotado entre 10 MB y 200 MB.
     */
    fun calcularLimiteBytes(): Long {
        val libre = espacioLibreRom()
        var limite = (libre.toDouble() * LIMITE_PORCENTAJE_ROM).toLong()
        return limite.coerceIn(LIMITE_MINIMO_BYTES, LIMITE_MAXIMO_BYTES)
    }

    /** Tamaño total actual ocupado por todos los archivos del historial. */
    private fun tamañoTotalHistorial(): Long {
        return directorioHistorial.listFiles()
            ?.filter { it.name != ARCHIVO_INDICE }
            ?.sumOf { it.length() }
            ?: 0
    }

    /** Carga el índice de registros desde el archivo JSON. */
    private fun cargarIndice(): MutableList<HistorialRegistro> {
        if (!archivoIndice.exists()) {
            return mutableListOf()
        }
        return try {
            val reader = BufferedReader(FileReader(archivoIndice, Charsets.UTF_8))
            val tipoLista = object : TypeToken<List<HistorialRegistro>>() {}.type
            val lista: List<HistorialRegistro>? = gson.fromJson(reader, tipoLista)
            reader.close()
            (lista ?: mutableListOf()).toMutableList()
        } catch (e: IOException) {
            mutableListOf()
        }
    }

    /** Guarda el índice completo en el archivo JSON. */
    private fun guardarIndice(registros: List<HistorialRegistro>) {
        val writer = BufferedWriter(FileWriter(archivoIndice, Charsets.UTF_8))
        val tipo = object : TypeToken<List<HistorialRegistro>>() {}.type
        gson.toJson(registros, tipo, writer)
        writer.close()
    }

    /**
     * Registra una nueva conversión exportada. Crea el archivo permanente y
     * agrega la entrada al índice. Si se supera el límite de ROM, elimina los
     * registros más antiguos hasta entrar en el límite.
     */
    fun registrarConversion(
        formato: String,
        nombreArchivo: String,
        archivo: File,
        textoPreview: String,
        uriImagen: String? = null
    ): HistorialRegistro {
        val id = System.currentTimeMillis().toString()
        val fechaMillis = System.currentTimeMillis()
        val fecha = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
            .format(Date(fechaMillis))

        val registro = HistorialRegistro(
            id = id,
            fecha = fecha,
            fechaMillis = fechaMillis,
            formato = formato,
            nombreArchivo = nombreArchivo,
            ruta = archivo.absolutePath,
            tamanoBytes = archivo.length(),
            textoPreview = textoPreview.take(200),
            uriImagen = uriImagen
        )

        val registros = cargarIndice()
        registros.add(0, registro)  // más reciente primero
        guardarIndice(registros)

        // Aplicar límite de ROM: eliminar los más antiguos mientras se exceda.
        aplicarLimiteRom(registros)

        return registro
    }

    /**
     * Registra una conversión exportada a una URI elegida por el usuario
     * (diálogo "Guardar como..."), sin requerir un File local.
     */
    fun registrarConversionUri(
        formato: String,
        nombreArchivo: String,
        uri: Uri,
        textoPreview: String,
        uriImagen: String? = null,
        tamañoBytes: Long = 0
    ): HistorialRegistro {
        val id = System.currentTimeMillis().toString()
        val fechaMillis = System.currentTimeMillis()
        val fecha = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
            .format(Date(fechaMillis))

        val registro = HistorialRegistro(
            id = id,
            fecha = fecha,
            fechaMillis = fechaMillis,
            formato = formato,
            nombreArchivo = nombreArchivo,
            ruta = uri.toString(),
            tamanoBytes = tamañoBytes,
            textoPreview = textoPreview.take(200),
            uriImagen = uriImagen
        )

        val registros = cargarIndice()
        registros.add(0, registro)
        guardarIndice(registros)

        aplicarLimiteRom(registros)

        return registro
    }

    private fun aplicarLimiteRom(registros: MutableList<HistorialRegistro>) {
        val limite = calcularLimiteBytes()
        var tamañoActual = tamañoTotalHistorial()

        // Ordenar por fecha ascendente para borrar los más antiguos primero.
        val ordenados = registros.sortedBy { it.fechaMillis }
        var i = 0
        while (tamañoActual > limite && i < ordenados.size) {
            val viejo = ordenados[i]
            val archivoViejo = File(viejo.ruta)
            if (archivoViejo.exists()) {
                tamañoActual -= archivoViejo.length()
                archivoViejo.delete()
            }
            registros.remove(viejo)
            i++
        }
        guardarIndice(registros)
    }

    /** Devuelve todos los registros ordenados del más reciente al más antiguo. */
    fun listarRegistros(): List<HistorialRegistro> {
        return cargarIndice().sortedByDescending { it.fechaMillis }
    }

    /** Elimina un registro y su archivo asociado. */
    fun eliminarRegistro(registro: HistorialRegistro): Boolean {
        val archivo = File(registro.ruta)
        val borrado = if (archivo.exists()) archivo.delete() else true
        val registros = cargarIndice().filter { it.id != registro.id }
        guardarIndice(registros)
        return borrado
    }

    /** Elimina todo el historial y sus archivos. */
    fun limpiarTodo(): Boolean {
        val archivos = directorioHistorial.listFiles() ?: emptyArray()
        var todoBorrado = true
        for (archivo in archivos) {
            if (!archivo.delete()) {
                todoBorrado = false
            }
        }
        return todoBorrado
    }

    /** Devuelve una cadena legible con el espacio usado y el límite. */
    fun resumenEspacio(): String {
        val usado = tamañoTotalHistorial()
        val limite = calcularLimiteBytes()
        val libre = espacioLibreRom()
        return "Usado: ${formatearBytes(usado)} / Límite: ${formatearBytes(limite)} " +
            "(ROM libre: ${formatearBytes(libre)})"
    }

    private fun formatearBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1048576 -> "${bytes / 1024} KB"
            else -> "${bytes / 1048576} MB"
        }
    }
}
