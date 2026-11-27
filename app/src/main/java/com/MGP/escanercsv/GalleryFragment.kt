package com.MGP.escanercsv

import android.Manifest
import android.app.Activity
import androidx.appcompat.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.MGP.escanercsv.ocr.OcrManager
import com.MGP.escanercsv.ocr.OcrResult
import com.google.mlkit.vision.text.Text
import com.MGP.escanercsv.tabla.estilo.TablaEstiloDetector
import com.MGP.escanercsv.credito.CreditosStore
import com.MGP.escanercsv.cloud.CloudScanResponse
import com.MGP.escanercsv.cloud.ScanService
import com.MGP.escanercsv.cloud.textoPlano
import com.MGP.escanercsv.credito.ValidacionCreditosNube.ejecutarConCreditoNube
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.Result
import kotlin.text.Charsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GalleryFragment : Fragment() {

    private val TAG = "GalleryFragment"

    private lateinit var btnGaleria: Button
    private lateinit var btnGuardarCSV: Button
    private lateinit var btnVerCSV: Button
    private lateinit var btnVerTextoDetectado: Button
    private lateinit var imgVistaPrevia: ImageView
    private lateinit var txtTextoDetectado: TextView
    private lateinit var txtEstado: TextView
    private lateinit var txtAvisoModoSinConexion: TextView
    private lateinit var btnOtraPasada: Button

    private var uriImagenSeleccionada: Uri? = null
    private var textoDetectado: String = ""
    private var ultimoResultadoOcr: Text? = null
    private lateinit var viewModel: EscanerCSVViewModel
    private lateinit var exportManager: ExportManager
    private lateinit var dialogoCarga: AlertDialog
    private var pasadasOcr = 0
    private var uriUltimoRecorte: Uri? = null
    private lateinit var ocrManager: OcrManager
    private lateinit var prefs: SharedPreferences
    private var contenidoCsvPendiente: String? = null

    companion object {
        private const val CODIGO_PERMISOS = 100
        private const val CODIGO_GALERIA = 102
        private const val CODIGO_CORTE = 103
        private const val CODIGO_GUARDAR_CSV_COMO = 104
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_gallery, container, false)

        btnGaleria = view.findViewById(R.id.btnAbrirGaleria)
        btnGuardarCSV = view.findViewById(R.id.btnGuardarCSV)
        btnVerCSV = view.findViewById(R.id.btnVerCSV)
        btnVerTextoDetectado = view.findViewById(R.id.btnVerTextoDetectado)
        btnOtraPasada = view.findViewById(R.id.btnOtraPasada)
        btnOtraPasada.setOnClickListener {
            val bitmap = uriUltimoRecorte?.let { cargarBitmapDesdeUri(it) }
            if (bitmap != null) {
                pasadasOcr++
                txtEstado.text = requireContext().getString(R.string.estado_pasada_ocr, pasadasOcr)
                dialogoCarga.show()
                btnGuardarCSV.isEnabled = false
                btnVerCSV.isEnabled = false
                btnOtraPasada.isEnabled = false
                procesarImagenConOCR(bitmap)
            } else {
                txtEstado.text = requireContext().getString(R.string.estado_no_recargar)
            }
        }
        imgVistaPrevia = view.findViewById(R.id.imgVistaPrevia)
        txtTextoDetectado = view.findViewById(R.id.txtTextoDetectado)
        txtEstado = view.findViewById(R.id.txtEstado)
        txtAvisoModoSinConexion = view.findViewById(R.id.txtAvisoModoSinConexion)

        viewModel = ViewModelProvider(requireActivity()).get(EscanerCSVViewModel::class.java)
        ocrManager = OcrManager.get(requireContext().applicationContext)
        exportManager = ExportManager(
            requireContext(),
            requireActivity(),
            viewModel,
            { mensaje -> txtEstado.text = mensaje },
            { mensaje, duracion -> Toast.makeText(requireContext(), mensaje, duracion).show() }
        )
        prefs = requireContext().getSharedPreferences("escanercsv_prefs", Context.MODE_PRIVATE)
        CreditosStore.init(requireContext().applicationContext)

        exportManager.onGuardarCsvComo = { contenido ->
            contenidoCsvPendiente = contenido
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/csv"
                val fecha = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                putExtra(Intent.EXTRA_TITLE, "escaner_$fecha.csv")
            }
            startActivityForResult(intent, CODIGO_GUARDAR_CSV_COMO)
        }

        btnGaleria.setOnClickListener {
            verificarPermisosYABrirGaleria()
        }

        btnGuardarCSV.setOnClickListener {
            Log.d(TAG, "btnGuardarCSV clickeado")
            exportarConCredito {
                exportManager.exportarACsv(textoDetectado, ultimoResultadoOcr)
            }
        }

        btnVerCSV.setOnClickListener {
            Log.d(TAG, "btnVerCSV clickeado")
            exportarConCredito {
                exportManager.compartirCSV(textoDetectado, ultimoResultadoOcr)
            }
        }

        btnVerTextoDetectado.setOnClickListener {
            if (textoDetectado.isNotEmpty()) {
                mostrarDialogoTextoDetectado()
            }
        }

        btnGuardarCSV.isEnabled = false
        btnVerCSV.isEnabled = false
        btnVerTextoDetectado.isEnabled = false
        btnOtraPasada.visibility = android.view.View.GONE

        dialogoCarga = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialogo_procesando_titulo)
            .setMessage(R.string.dialogo_procesando_mensaje)
            .setCancelable(false)
            .create()

        txtTextoDetectado.movementMethod = android.text.method.ScrollingMovementMethod()

        if (!permisosConcedidos()) {
            solicitarPermisos()
        }

        return view
    }

    override fun onResume() {
        super.onResume()
        val modoNube = prefs.getBoolean("modo_nube", false)
        txtAvisoModoSinConexion.visibility = if (modoNube) View.GONE else View.VISIBLE
    }

    private fun permisosConcedidos(): Boolean {
        val contexto = requireContext()
        return ContextCompat.checkSelfPermission(contexto, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                permisoLecturaImagenesConcedido()
    }

    private fun permisoLecturaImagenesConcedido(): Boolean {
        val contexto = requireContext()
        return when {
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU -> {
                ContextCompat.checkSelfPermission(contexto, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            }
            else -> {
                ContextCompat.checkSelfPermission(contexto, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
        }
    }

    private fun solicitarPermisos() {
        val permisos = mutableListOf(Manifest.permission.CAMERA)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            permisos.add(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            permisos.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        ActivityCompat.requestPermissions(
            requireActivity(),
            permisos.toTypedArray(),
            CODIGO_PERMISOS
        )
    }

    private fun verificarPermisosYABrirGaleria() {
        if (permisosConcedidos()) {
            abrirGaleriaDelSistema()
        } else if (permisosDenegadosPermanentemente()) {
            mostrarDialogoConfigurarPermisos()
        } else {
            solicitarPermisos()
        }
    }

    private fun abrirGaleriaDelSistema() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        intent.type = "image/*"
        startActivityForResult(intent, CODIGO_GALERIA)
    }

    private fun permisosDenegadosPermanentemente(): Boolean {
        val contexto = requireContext()
        return ActivityCompat.shouldShowRequestPermissionRationale(requireActivity(), Manifest.permission.CAMERA) == false &&
                !permisosConcedidos()
    }

    private fun mostrarDialogoConfigurarPermisos() {
        val alerta = androidx.appcompat.app.AlertDialog.Builder(requireContext())
        alerta.setTitle(R.string.dialogo_permisos_titulo)
        alerta.setMessage(requireContext().getString(R.string.dialogo_permisos_mensaje) + "\n" +
            requireContext().getString(R.string.dialogo_permisos_positivo))
        alerta.setPositiveButton(requireContext().getString(R.string.dialogo_permisos_positivo)) { _, _ ->
            abrirConfiguracionPermisos()
        }
        alerta.setNegativeButton(R.string.btn_cancelar) { _, _ -> }
        alerta.show()
    }

    private fun abrirConfiguracionPermisos() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        val uri = Uri.fromParts("package", requireContext().packageName, null)
        intent.data = uri
        startActivity(intent)
    }

    private fun lanzarCrop(uri: Uri, esHojaCalculo: Boolean = false) {
        if (uri == null) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("URI inválido")
                .setMessage("Error: URI de imagen inválido")
                .setPositiveButton("Aceptar") { _, _ -> }
                .show()
            return
        }
        val intent = Intent(requireContext(), CropActivity::class.java)
        intent.putExtra("uriImagen", uri)
        intent.putExtra("esHojaCalculo", esHojaCalculo)
        startActivityForResult(intent, CODIGO_CORTE)
    }

    private fun formatearTamaño(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1048576 -> "${bytes / 1024} KB"
            else -> "${bytes / 1048576} MB"
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permisos: Array<String>,
        resultados: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permisos, resultados)
        if (requestCode == CODIGO_PERMISOS) {
            if (permisosConcedidos()) {
                txtEstado.text = requireContext().getString(R.string.estado_permisos_concedidos)
            } else {
                txtEstado.text = requireContext().getString(R.string.estado_permisos_denegados)
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.dialogo_permisos_titulo)
                    .setMessage(R.string.dialogo_permisos_mensaje)
                    .setPositiveButton(R.string.dialogo_permisos_positivo) { _, _ -> }
                    .show()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == CODIGO_GALERIA) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                val uriSeleccionada = data.data
                if (uriSeleccionada != null) {
                    uriImagenSeleccionada = uriSeleccionada
                    uriUltimoRecorte = uriSeleccionada
                    imgVistaPrevia.setImageURI(uriSeleccionada)
                    imgVistaPrevia.visibility = View.VISIBLE
                    txtEstado.text = "Imagen seleccionada: ${uriSeleccionada.lastPathSegment ?: "desconocida"}"

                    val bitmapSeleccionada = cargarBitmapDesdeUri(uriSeleccionada)
                    if (bitmapSeleccionada != null) {
                        java.lang.Thread {
                            val esHoja = DeteccionHojaCalculo.esHojaDeCalculo(bitmapSeleccionada, requireContext())
                            requireActivity().runOnUiThread {
                                lanzarCrop(uriSeleccionada, esHoja)
                                bitmapSeleccionada.recycle()
                            }
                        }.start()
                    } else {
                        lanzarCrop(uriSeleccionada, false)
                    }
                }
            } else if (resultCode == Activity.RESULT_CANCELED) {
                txtEstado.text = "Selección cancelada"
            }
        }

        if (requestCode == CODIGO_CORTE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                val uriRecortada = data.getParcelableExtra<Uri>("uriRecortado")
                if (uriRecortada != null) {
                    uriImagenSeleccionada = uriRecortada
                    uriUltimoRecorte = uriRecortada
                    imgVistaPrevia.setImageURI(uriRecortada)
                    imgVistaPrevia.visibility = View.VISIBLE
                    val bitmap = cargarBitmapDesdeUri(uriRecortada)
                    if (bitmap != null) {
                        textoDetectado = ""
                        txtTextoDetectado.text = ""
                        procesarImagenConOCR(bitmap)
                        txtEstado.text = "Imagen recortada, procesando OCR..."
                    } else {
                        txtEstado.text = "Error: no se pudo cargar la imagen recortada"
                    }
                }
            } else if (resultCode == Activity.RESULT_CANCELED) {
                txtEstado.text = "Recorte cancelado"
            }
        }

        if (requestCode == CODIGO_GUARDAR_CSV_COMO) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                data.data?.let { uri ->
                    contenidoCsvPendiente?.let { contenido ->
                        escribirCsvEnUri(uri, contenido)
                    }
                }
            }
            contenidoCsvPendiente = null
        }
    }

    private fun cargarBitmapDesdeUri(uri: Uri): Bitmap? {
        return try {
            BitmapFactory.decodeStream(requireContext().contentResolver.openInputStream(uri))
        } catch (e: Exception) {
            null
        }
    }

    private fun obtenerNombreArchivoDesdeUri(uri: Uri): String {
        return try {
            val proyeccion = arrayOf(MediaStore.Images.Media.DISPLAY_NAME)
            val cursor: Cursor? = requireContext().contentResolver.query(uri, proyeccion, null, null, null)
            val nombre = if (cursor != null && cursor.moveToFirst()) {
                val indiceColumna = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                cursor.getString(indiceColumna)
            } else {
                uri.lastPathSegment ?: "imagen_desconocida"
            }
            cursor?.close()
            nombre
        } catch (e: Exception) {
            uri.lastPathSegment ?: "imagen_desconocida"
        }
    }

    private fun procesarImagenConOCR(bitmap: Bitmap) {
        btnGuardarCSV.isEnabled = false
        btnVerCSV.isEnabled = false
        txtTextoDetectado.text = ""
        textoDetectado = ""
        ultimoResultadoOcr = null
        dialogoCarga.show()

        java.lang.Thread {
            val ocrResult = ocrManager.reconocer(bitmap)
            requireActivity().runOnUiThread {
                dialogoCarga.dismiss()
                val textoRaw = ocrManager.obtenerTextoRaw()
                ultimoResultadoOcr = if (textoRaw is Text) textoRaw else null
                textoDetectado = ocrResult.texto
                txtTextoDetectado.text = ""
                txtEstado.text = requireContext().getString(R.string.estado_texto_detectado)
                btnGuardarCSV.isEnabled = textoDetectado.isNotEmpty()
                btnVerCSV.isEnabled = textoDetectado.isNotEmpty()
                btnVerTextoDetectado.isEnabled = textoDetectado.isNotEmpty()
                btnOtraPasada.visibility = View.VISIBLE
                pasadasOcr = 0
                viewModel.setEstado(textoDetectado, uriImagenSeleccionada, uriImagenSeleccionada?.lastPathSegment ?: "imagen_desconocida")

                java.lang.Thread {
                    val estilo = TablaEstiloDetector.detectarEstilo(bitmap, ultimoResultadoOcr)
                    requireActivity().runOnUiThread {
                        viewModel.setEstiloTabla(estilo)
                        txtEstado.text = requireContext().getString(R.string.estilo_tabla_detectado, (estilo.confianza * 100).toInt())
                    }
                }.start()
            }
        }.start()
    }

    private fun exportarConCredito(accion: () -> Unit) {
        val modoNube = prefs.getBoolean("modo_nube", false)
        val motor = prefs.getString("motor_nube", "google") ?: "google"
        if (!modoNube || motor != "google") {
            ejecutarConCreditoNube(viewModel, accion)
            return
        }
        val uri = uriImagenSeleccionada
        val archivo = uri?.path?.let { File(it) }
        if (archivo == null || !archivo.exists()) {
            AlertDialog.Builder(requireContext())
                .setTitle("Sin imagen para la nube")
                .setMessage("No hay imagen de archivo para enviar a Google Document AI.")
                .setPositiveButton("Aceptar") { _, _ ->
                    ejecutarConCreditoNube(viewModel, accion)
                }
                .show()
            return
        }
        txtEstado.text = "Enviando a Google Document AI…"
        dialogoCarga.show()
        val baseUrl = requireContext().getString(R.string.url_servidor_creditos)
        val apiKey = requireContext().getString(R.string.api_key_servidor)
        java.lang.Thread {
            val resultado = ScanService.get(baseUrl, apiKey).escanearImagen(archivo)
            requireActivity().runOnUiThread {
                dialogoCarga.dismiss()
                if (resultado.isSuccess) {
                    val respuesta = resultado.getOrElse { CloudScanResponse(emptyList(), 0) }
                    textoDetectado = respuesta.textoPlano()
                    txtTextoDetectado.text = ""
                    ultimoResultadoOcr = null
                    btnGuardarCSV.isEnabled = textoDetectado.isNotEmpty()
                    btnVerCSV.isEnabled = textoDetectado.isNotEmpty()
                    btnVerTextoDetectado.isEnabled = textoDetectado.isNotEmpty()
                    viewModel.setEstado(
                        textoDetectado,
                        uriImagenSeleccionada,
                        uriImagenSeleccionada?.lastPathSegment ?: "documento.jpg"
                    )
                    if (textoDetectado.isNotEmpty()) {
                        ejecutarConCreditoNube(viewModel, accion)
                    } else {
                        AlertDialog.Builder(requireContext())
                            .setTitle("Sin texto detectado")
                            .setMessage("Google Document AI no devolvio texto.")
                            .setPositiveButton("Aceptar") { _, _ -> }
                            .show()
                    }
                } else {
                    val excepcion = resultado.exceptionOrNull()
                    AlertDialog.Builder(requireContext())
                        .setTitle("Error en escaneo cloud")
                        .setMessage("${excepcion?.message ?: "desconocido"}")
                        .setPositiveButton("Aceptar") { _, _ ->
                            ejecutarConCreditoNube(viewModel, accion)
                        }
                        .show()
                }
            }
        }.start()
    }

    private fun escribirCsvEnUri(uri: Uri, contenido: String) {
        try {
            requireContext().contentResolver.openOutputStream(uri)?.use { salida ->
                salida.write("﻿".toByteArray(Charsets.UTF_8))
                salida.write(contenido.toByteArray(Charsets.UTF_8))
                if (!contenido.endsWith("\r\n")) {
                    salida.write("\r\n".toByteArray(Charsets.UTF_8))
                }
            }

            txtEstado.text = requireContext().getString(R.string.csv_guardado_en, uri)
            Toast.makeText(requireContext(), requireContext().getString(R.string.toast_csv_guardado, uri.lastPathSegment ?: uri.toString()), Toast.LENGTH_LONG).show()

            viewModel.setEstado(contenido, uri, uri.lastPathSegment ?: "escaner.csv")

            val historialManager = HistorialManager(requireContext())
            historialManager.registrarConversionUri(
                formato = "csv",
                nombreArchivo = uri.lastPathSegment ?: "escaner.csv",
                uri = uri,
                textoPreview = contenido,
                uriImagen = viewModel.uriImagen.value?.toString()
            )
        } catch (e: IOException) {
            txtEstado.text = requireContext().getString(R.string.error_guardar_csv, e.message)
            Toast.makeText(requireContext(), requireContext().getString(R.string.error_guardar_csv, e.message), Toast.LENGTH_LONG).show()
        }
    }

    private fun mostrarDialogoTextoDetectado() {
        val textoView = TextView(requireContext())
        textoView.text = textoDetectado
        textoView.textSize = 14f
        textoView.movementMethod = android.text.method.ScrollingMovementMethod()
        textoView.maxLines = 20
        textoView.setPadding(24, 24, 24, 24)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialogo_texto_detectado_titulo)
            .setView(textoView)
            .setPositiveButton(R.string.btn_aceptar) { _, _ -> }
            .show()
    }
}
