package com.MGP.escanercsv

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ListView
import android.widget.SimpleAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.MGP.escanercsv.EscanerCSVViewModel
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.text.Charsets

class HistoryFragment : Fragment() {

    private lateinit var lvRegistros: ListView
    private lateinit var txtResumen: TextView
    private lateinit var txtInfo: TextView
    private lateinit var btnRefrescar: Button
    private lateinit var btnBorrarTodo: Button
    private lateinit var viewModel: EscanerCSVViewModel
    private lateinit var historialManager: HistorialManager

    private val registros = mutableListOf<HistorialRegistro>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_history, container, false)

        lvRegistros = view.findViewById(R.id.lvRegistros)
        txtResumen = view.findViewById(R.id.txtResumen)
        txtInfo = view.findViewById(R.id.txtInfo)
        btnRefrescar = view.findViewById(R.id.btnRefrescar)
        btnBorrarTodo = view.findViewById(R.id.btnBorrarTodo)

        viewModel = ViewModelProvider(requireActivity()).get(EscanerCSVViewModel::class.java)
        historialManager = HistorialManager(requireContext())

        btnRefrescar.setOnClickListener { cargarHistorial() }

        btnBorrarTodo.setOnClickListener {
            val contexto = requireContext()
            AlertDialog.Builder(contexto)
                .setTitle(R.string.dialogo_borrar_titulo)
                .setMessage(R.string.dialogo_borrar_mensaje)
                .setPositiveButton(R.string.dialogo_borrar_positivo) { _, _ ->
                    if (historialManager.limpiarTodo()) {
                        cargarHistorial()
                        Toast.makeText(contexto, R.string.toast_historial_borrado, Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(contexto, R.string.toast_historial_no_borrado, Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.dialogo_borrar_negativo) { _, _ -> }
                .show()
        }

        lvRegistros.setOnItemClickListener { _, _, posicion, _ ->
            if (posicion in registros.indices) {
                verRegistro(registros[posicion])
            }
        }

        cargarHistorial()
        return view
    }

    override fun onResume() {
        super.onResume()
        cargarHistorial()
    }

    private fun cargarHistorial() {
        registros.clear()
        registros.addAll(historialManager.listarRegistros())

        val lista = registros.map { registro ->
            val fecha = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                .format(Date(registro.fechaMillis))
            val tamaño = formatearTamaño(registro.tamanoBytes)
            mapOf(
                "nombre" to "${registro.nombreArchivo} (${registro.formato.uppercase()})",
                "fecha" to "$fecha  •  $tamaño"
            )
        }

        val adapter = SimpleAdapter(
            requireContext(),
            lista,
            android.R.layout.simple_list_item_2,
            arrayOf("nombre", "fecha"),
            intArrayOf(android.R.id.text1, android.R.id.text2)
        )
        lvRegistros.adapter = adapter

        txtResumen.text = historialManager.resumenEspacio()

        if (registros.isEmpty()) {
            txtInfo.text = requireContext().getString(R.string.historial_vacio)
            btnBorrarTodo.isEnabled = false
        } else {
            txtInfo.text = requireContext().getString(R.string.historial_disponible, registros.size)
            btnBorrarTodo.isEnabled = true
        }
    }

    private fun verRegistro(registro: HistorialRegistro) {
        val archivo = File(registro.ruta)
        if (!archivo.exists()) {
            txtInfo.text = requireContext().getString(R.string.historial_archivo_no_existe, registro.nombreArchivo)
            return
        }

        when (registro.formato) {
            "csv", "html" -> mostrarTextoArchivo(archivo, registro)
            "xlsx" -> {
                val contexto = requireContext()
                txtInfo.text = contexto.getString(R.string.historial_xlsx_titulo, registro.nombreArchivo) + "\n" +
                    contexto.getString(R.string.historial_xlsx_tamaño, formatearTamaño(registro.tamanoBytes)) + "\n" +
                    contexto.getString(R.string.historial_xlsx_fecha, registro.fecha) + "\n\n" +
                    contexto.getString(R.string.historial_xlsx_instruccion)
                compartirRegistro(registro)
            }
        }
    }

    private fun mostrarTextoArchivo(archivo: File, registro: HistorialRegistro) {
        try {
            val reader = BufferedReader(InputStreamReader(FileInputStream(archivo), Charsets.UTF_8))
            val lineas = mutableListOf<String>()
            var linea: String?
            var primeraLinea = true
            while (reader.readLine().also { linea = it } != null) {
                if (linea != null) {
                    if (primeraLinea && linea.startsWith("﻿")) {
                        linea = linea.substring(1)
                        primeraLinea = false
                    }
                    lineas.add(linea)
                }
            }
            reader.close()

            val contenido = lineas.joinToString("\n")
            val contexto = requireContext()
            val textoCompleto = contexto.getString(R.string.historial_archivo_detalle,
                registro.nombreArchivo,
                registro.formato.uppercase(),
                registro.fecha,
                formatearTamaño(registro.tamanoBytes),
                contenido.take(3000))
            txtInfo.text = if (contenido.length > 3000) {
                "$textoCompleto\n\n${contexto.getString(R.string.historial_contenido_truncado)}"
            } else {
                textoCompleto
            }
        } catch (e: IOException) {
            txtInfo.text = requireContext().getString(R.string.historial_error_leer, e.message ?: "desconocido")
        }
    }

    private fun compartirRegistro(registro: HistorialRegistro) {
        val archivo = File(registro.ruta)
        if (!archivo.exists()) {
            Toast.makeText(requireContext(), R.string.historial_archivo_no_existe_corto, Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            requireContext(),
            "com.MGP.escanercsv.fileprovider",
            archivo
        )
        val mimeType = when (registro.formato) {
            "csv" -> "text/csv"
            "html" -> "text/html"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        requireContext().startActivity(Intent.createChooser(intent, requireContext().getString(R.string.historial_compartir_con, registro.formato.uppercase())))
    }

    private fun formatearTamaño(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1048576 -> "${bytes / 1024} KB"
            else -> "${bytes / 1048576} MB"
        }
    }
}
