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
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.MGP.escanercsv.ocr.OcrManager
import com.MGP.escanercsv.ocr.OcrResult
import com.MGP.escanercsv.ocr.ImagePreprocessor
import com.MGP.escanercsv.pdf.PdfPageRenderer
import com.MGP.escanercsv.pdf.PdfTableExtractor
import com.google.mlkit.vision.text.Text
import com.MGP.escanercsv.tabla.TableDetector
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

    // --- Campos de PDF ---
    private lateinit var btnAbrirPdf: Button
    private lateinit var layoutControlesPdf: LinearLayout
    private lateinit var btnPdfAnterior: Button
    private lateinit var btnPdfSiguiente: Button
    private lateinit var txtPaginaPdf: TextView
    private lateinit var btnProcesarPdf: Button
    private lateinit var btnExportarXlsxPdf: Button
    private lateinit var pdfRenderer: PdfPageRenderer
    private lateinit var pdfTableExtractor: PdfTableExtractor
    private var uriPdfSeleccionada: Uri? = null
    private var paginaActualPdf = 0
    private var totalPaginasPdf = 0
    private var bitmapPaginaPdf: Bitmap? = null

    companion object {
        private const val CODIGO_PERMISOS = 100
        private const val CODIGO_GALERIA = 102
        private const val CODIGO_CORTE = 103
        private const val CODIGO_GUARDAR_CSV_COMO = 104
        private const val CODIGO_ABRIR_PDF = 105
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

        pdfRenderer = PdfPageRenderer(requireContext().applicationContext)
        pdfTableExtractor = PdfTableExtractor(requireContext().applicationContext)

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
            if (ultimoResultadoOcr == null) {
                Toast.makeText(requireContext(), requireContext().getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            exportarConCredito {
                exportManager.exportarACsv(textoDetectado, ultimoResultadoOcr)
            }
        }

        btnVerCSV.setOnClickListener {
            Log.d(TAG, "btnVerCSV clickeado")
            if (ultimoResultadoOcr == null) {
                Toast.makeText(requireContext(), requireContext().getString(R.string.exportar_no_texto), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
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

        // --- Botón seleccionar PDF ---
        btnAbrirPdf = view.findViewById(R.id.btnAbrirPdf)
        btnAbrirPdf.setOnClickListener {
            abrirSelectorPdf()
        }

        // --- Controles de navegación de PDF ---
        layoutControlesPdf = view.findViewById(R.id.layoutControlesPdf)
        btnPdfAnterior = view.findViewById(R.id.btnPdfAnterior)
        btnPdfSiguiente = view.findViewById(R.id.btnPdfSiguiente)
        txtPaginaPdf = view.findViewById(R.id.txtPaginaPdf)
        btnProcesarPdf = view.findViewById(R.id.btnProcesarPdf)
        btnExportarXlsxPdf = view.findViewById(R.id.btnExportarXlsxPdf)

        btnExportarXlsxPdf.setOnClickListener {
            val estructuras = exportManager.estructuraPdfCombinada
            if (estructuras.isEmpty()) {
                Toast.makeText(requireContext(), "No hay tabla de PDF para exportar a XLSX", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Pedir al usuario un nombre de archivo antes de guardar
            val input = EditText(requireContext())
            input.setText("escaner_resultados_pdf.xlsx")
            input.setSelectAllOnFocus(true)
            var dialogo: androidx.appcompat.app.AlertDialog? = null
            dialogo = androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("Guardar XLSX como")
                .setMessage("Escribe el nombre del archivo (con extensión .xlsx):")
                .setView(input)
                .setPositiveButton("Guardar") { _, _ ->
                    val nombre = input.text.toString().trim()
                    if (nombre.isEmpty()) {
                        Toast.makeText(requireContext(), "El nombre del archivo no puede estar vacío", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    if (!nombre.lowercase().endsWith(".xlsx")) {
                        Toast.makeText(requireContext(), "El nombre debe terminar en .xlsx", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val directorio = File(requireContext().getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "EscanerCSV")
                    if (!directorio.exists()) directorio.mkdirs()
                    val archivo = File(directorio, nombre)
                    if (archivo.exists()) {
                        // No cerrar el formulario: mantener el diálogo abierto para que el usuario cambie el nombre
                        Toast.makeText(requireContext(), "El nombre del archivo está en uso, cambie el nombre", Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }
                    // Nombre disponible: proceder a generar y guardar
                    dialogo?.dismiss()
                    generarYGuardarXlsxPdf(estructuras, archivo)
                }
                .setNegativeButton("Cancelar") { _, _ -> }
                .create()
            dialogo?.show()
        }

        btnPdfAnterior.setOnClickListener {
            if (paginaActualPdf > 0) {
                paginaActualPdf--
                mostrarPaginaPdf(paginaActualPdf)
            }
        }

        btnPdfSiguiente.setOnClickListener {
            if (paginaActualPdf < totalPaginasPdf - 1) {
                paginaActualPdf++
                mostrarPaginaPdf(paginaActualPdf)
            }
        }

        btnProcesarPdf.setOnClickListener {
            dialogoCarga.show()
            btnGuardarCSV.isEnabled = false
            btnVerCSV.isEnabled = false
            btnVerTextoDetectado.isEnabled = false

            val uriPdf = uriPdfSeleccionada
            if (uriPdf != null) {
                procesarPaginaPdfConPdfBox(uriPdf, paginaActualPdf)
            } else {
                dialogoCarga.dismiss()
                txtEstado.text = requireContext().getString(R.string.pdf_error_render)
            }
        }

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

    override fun onDestroyView() {
        super.onDestroyView()
        // Reciclar bitmap del PDF para evitar fuga de memoria
        bitmapPaginaPdf?.recycle()
        bitmapPaginaPdf = null
        // Cerrar documentos PDF cacheados para liberar memoria y archivos temporales
        pdfTableExtractor.cerrarTodosLosDocumentos()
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

        if (requestCode == CODIGO_ABRIR_PDF) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                val uriSeleccionada = data.data
                if (uriSeleccionada != null) {
                    uriPdfSeleccionada = uriSeleccionada
                    uriImagenSeleccionada = uriSeleccionada
                    textoDetectado = ""
                    txtTextoDetectado.text = ""
                    btnGuardarCSV.isEnabled = false
                    btnVerCSV.isEnabled = false
                    btnVerTextoDetectado.isEnabled = false
                    btnOtraPasada.visibility = android.view.View.GONE
                    imgVistaPrevia.visibility = View.GONE
                    layoutControlesPdf.visibility = View.GONE
                    btnProcesarPdf.visibility = View.GONE
                    btnExportarXlsxPdf.visibility = View.GONE
                    bitmapPaginaPdf = null
                    exportManager.estructuraPdf.clear()
                    pdfTableExtractor.cerrarTodosLosDocumentos()

                    java.lang.Thread {
                        val total = pdfRenderer.contarPaginas(uriSeleccionada)
                        requireActivity().runOnUiThread {
                            totalPaginasPdf = total
                            paginaActualPdf = 0
                            if (total > 0) {
                                txtEstado.text = "PDF cargado: $total página(s)"
                                mostrarPaginaPdf(0)
                            } else {
                                txtEstado.text = requireContext().getString(R.string.pdf_no_es_pdf)
                            }
                        }
                    }.start()
                }
            }
        }
    }

    private fun abrirSelectorPdf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, CODIGO_ABRIR_PDF)
    }

    /** Renderiza y muestra la página actual del PDF en la vista previa,
     *  y procesa automáticamente con PDFBox para extraer tablas. */
    private fun mostrarPaginaPdf(pagina: Int) {
        val uriPdf = uriPdfSeleccionada ?: return
        dialogoCarga.show()
        btnGuardarCSV.isEnabled = false
        btnVerCSV.isEnabled = false
        btnVerTextoDetectado.isEnabled = false

        java.lang.Thread {
            try {
                val bitmap = pdfRenderer.renderizarPagina(uriPdf, pagina)
                requireActivity().runOnUiThread {
                    dialogoCarga.dismiss()
                    // Reciclar bitmap anterior para evitar fuga de memoria
                    bitmapPaginaPdf?.recycle()
                    if (bitmap != null) {
                        bitmapPaginaPdf = bitmap
                        imgVistaPrevia.setImageBitmap(bitmap)
                        imgVistaPrevia.visibility = View.VISIBLE
                        layoutControlesPdf.visibility = View.VISIBLE
                        btnProcesarPdf.visibility = View.VISIBLE
                        txtPaginaPdf.text = requireContext().getString(
                            R.string.pdf_pagina, pagina + 1, totalPaginasPdf
                        )
                        viewModel.setEstadoPdf(
                            uriPdf,
                            uriPdf.lastPathSegment ?: "documento.pdf",
                            totalPaginasPdf
                        )
                        txtEstado.text = "Página ${pagina + 1} de $totalPaginasPdf cargada"
                    } else {
                        txtEstado.text = requireContext().getString(R.string.pdf_error_render)
                    }
                }

                // Procesar automáticamente con PDFBox para extraer tablas de esta página
                procesarPaginaPdfConPdfBox(uriPdf, pagina)
            } catch (e: Exception) {
                Log.e(TAG, "Error renderizando página PDF", e)
                requireActivity().runOnUiThread {
                    dialogoCarga.dismiss()
                    txtEstado.text = requireContext().getString(R.string.pdf_error_render)
                }
            }
        }.start()
    }

    /** Extrae tablas de la página actual del PDF usando PDFBox (coordenadas X/Y).
     *  Si encuentra tablas válidas, las guarda en exportManager.estructuraPdf y habilita
     *  la exportación a XLSX. Si no encuentra tablas, deja el botón PROCESAR ESTA PÁGINA
     *  disponible para fallback a OCR. */
    private fun procesarPaginaPdfConPdfBox(uriPdf: Uri, pagina: Int) {
        java.lang.Thread {
            try {
                val estructuras = pdfTableExtractor.extraerTablaDePaginaUri(uriPdf, pagina)
                requireActivity().runOnUiThread {
                    if (estructuras.isNotEmpty()) {
                        // Tabla extraída con éxito desde PDF - guardar para exportar XLSX
                        exportManager.estructuraPdf[pagina] = estructuras
                        val todasFilas = estructuras.flatMap { it.filas }
                        val textoBuilder = StringBuilder()
                        for (fila in todasFilas) {
                            textoBuilder.append(fila.joinToString(" | ") { it.texto })
                            textoBuilder.append("\n")
                        }
                        textoDetectado = textoBuilder.toString()
                        txtTextoDetectado.text = textoDetectado
                        ultimoResultadoOcr = null
                        btnGuardarCSV.isEnabled = true
                        btnVerCSV.isEnabled = true
                        btnVerTextoDetectado.isEnabled = true
                        btnExportarXlsxPdf.visibility = View.VISIBLE
                        txtEstado.text = "Tabla extraída del PDF: ${todasFilas.size} filas"

                        // Ocultar controles de OCR que no aplican al flujo PDF
                        btnOtraPasada.visibility = android.view.View.GONE
                    } else {
                        // No se encontró tabla con PDFBox: dejar botón PROCESAR para fallback OCR
                        exportManager.estructuraPdf.remove(pagina)
                        btnExportarXlsxPdf.visibility = View.GONE
                        txtEstado.text = "No se detectó tabla en la página ${pagina + 1}"
                    }
                    dialogoCarga.dismiss()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error procesando PDF con PDFBox", e)
                requireActivity().runOnUiThread {
                    dialogoCarga.dismiss()
                    txtEstado.text = "Error procesando PDF: ${e.message ?: "desconocido"}"
                }
            }
        }.start()
    }

    private fun cargarBitmapDesdeUri(uri: Uri): Bitmap? {
        return try {
            BitmapFactory.decodeStream(requireContext().contentResolver.openInputStream(uri))
        } catch (e: Exception) {
            null
        }
    }

    /** Genera el XLSX desde las estructuras de tabla, lo guarda en el archivo indicado y lo abre automáticamente. */
    private fun generarYGuardarXlsxPdf(estructuras: List<TableDetector.TableStructure>, archivo: File) {
        dialogoCarga.show()
        btnGuardarCSV.isEnabled = false
        btnVerCSV.isEnabled = false
        btnVerTextoDetectado.isEnabled = false

        java.lang.Thread {
            try {
                val estilo = viewModel.estiloTabla.value
                val uriLocal = uriPdfSeleccionada
                val xlsx = if (uriLocal != null && pdfTableExtractor.coordenadasYImprecises(uriLocal)) {
                    // Fallback: texto plano cuando las coordenadas Y son imprecisas
                    val lineas = pdfTableExtractor.extraerTextoPlano(uriLocal)
                    exportManager.generarXlsxDesdeTextoPlano(lineas, "ccaa", estilo)
                } else {
                    exportManager.generarXlsxDesdePdfMulti(estructuras, "Pagina", estilo)
                }

                // Escribir XLSX a disco en hilo de fondo (no bloquear la UI)
                if (archivo.exists()) archivo.delete()
                archivo.parentFile.mkdirs()
                FileOutputStream(archivo).use { salida ->
                    salida.write(xlsx)
                    salida.flush()
                }

                requireActivity().runOnUiThread {
                    dialogoCarga.dismiss()
                    txtEstado.text = "XLSX guardado en: ${archivo.absolutePath}"
                    Toast.makeText(requireContext(), "XLSX guardado", Toast.LENGTH_LONG).show()
                    val uriXlsx = androidx.core.content.FileProvider.getUriForFile(
                        requireContext(), "com.MGP.escanercsv.fileprovider", archivo)
                    viewModel.setEstado(archivo.name, uriXlsx, archivo.name)

                    // Abrir el XLSX generado con una app compatible (Excel, WPS, LibreOffice, etc.)
                    try {
                        val abrir = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uriXlsx, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        requireContext().startActivity(abrir)
                    } catch (e: android.content.ActivityNotFoundException) {
                        Toast.makeText(requireContext(), "No hay app instalada para abrir archivos XLSX", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                requireActivity().runOnUiThread {
                    dialogoCarga.dismiss()
                    txtEstado.text = "Error exportando XLSX: ${e.message ?: "desconocido"}"
                    Toast.makeText(requireContext(), "Error XLSX: ${e.message ?: "desconocido"}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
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
            // Preprocesamiento desactivado por defecto para no romper el OCR.
            // Se puede reactivar desde ImagePreprocessor.procesar() si es necesario.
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
