package com.MGP.escanercsv

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.MGP.escanercsv.credito.CreditoCliente
import com.MGP.escanercsv.credito.CreditoResult
import com.MGP.escanercsv.credito.CreditosStore
import com.MGP.escanercsv.integrity.AppSignatureVerifier
import com.MGP.escanercsv.integrity.DebuggerDetector
import com.MGP.escanercsv.integrity.MemoryEditorDetector
import com.MGP.escanercsv.integrity.RootDetector
import com.MGP.escanercsv.ocr.OcrManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Pantalla de Opciones de EscanerCSV.
 *
 * Permite configurar:
 * - Idioma de la app (español o inglés).
 * - Motor de OCR a usar (ML Kit o Tesseract).
 * - Idioma para MLKit (español o inglés).
 * - Escaneo en la nube: modo en línea / sin conexión, créditos restantes,
 *   motor de la nube (Google Document AI o AWS Textract), compra de créditos
 *   vía PayPal.me, envío de comprobante y canje de código de activación.
 *
 * Los valores se guardan en SharedPreferences y se leen en CameraFragment y
 * GalleryFragment al momento de exportar.
 */
class OptionsFragment : Fragment() {

    private lateinit var prefs: SharedPreferences
    private lateinit var ocrManager: OcrManager
    private lateinit var viewModel: EscanerCSVViewModel

    companion object {
        // Claves de SharedPreferences
        private const val PREF_MLKIT_LANGUAGE = "mlkit_language"
        private const val PREF_OCR_ENGINE = "ocr_engine"

        // Valores posibles para el idioma de MLKit
        private const val LANG_SPANISH = "es"
        private const val LANG_ENGLISH = "en"

        // Preferencias de créditos y modo en línea
        private const val PREF_MODO_NUBE = "modo_nube"
        private const val PREF_CREDITOS_NUBE = "creditos_nube"
        private const val PREF_ESTADO_ACTIVACION = "estado_activacion"
        private const val PREF_MOTOR_NUBE = "motor_nube"

        // Preprocesamiento de imagen para OCR
        private const val PREF_PREPROCESAR = "preprocesar_imagen"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_options, container, false)

        prefs = requireContext().getSharedPreferences("escanercsv_prefs", android.content.Context.MODE_PRIVATE)
        ocrManager = OcrManager.get(requireContext().applicationContext)
        viewModel = ViewModelProvider(requireActivity()).get(EscanerCSVViewModel::class.java)

        val spinnerIdiomaApp = view.findViewById<Spinner>(R.id.spinnerIdiomaApp)
        val spinnerMotor = view.findViewById<Spinner>(R.id.spinnerMotorOcr)
        val spinnerIdioma = view.findViewById<Spinner>(R.id.spinnerIdiomaMlkit)

        // --- Spinner: Idioma de la app ---
        val idiomaAppGuardado = LocaleHelper.getSavedLanguage(requireContext())
        spinnerIdiomaApp.setSelection(if (idiomaAppGuardado == LocaleHelper.LANG_ENGLISH) 1 else 0)

        spinnerIdiomaApp.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: View?, position: Int, id: Long) {
                val lang = if (position == 1) LocaleHelper.LANG_ENGLISH else LocaleHelper.LANG_SPANISH
                val actual = LocaleHelper.getSavedLanguage(requireContext())
                if (lang != actual) {
                    LocaleHelper.saveLanguage(requireContext(), lang)
                    requireActivity().recreate()
                }
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) {
                // No-op
            }
        }

        // --- Spinner: Motor de OCR ---
        val motorGuardado = ocrManager.obtenerNombreMotor()
        spinnerMotor.setSelection(if (motorGuardado == "tesseract") 1 else 0)

        spinnerMotor.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: View?, position: Int, id: Long) {
                val nombreMotor = if (position == 1) "tesseract" else "mlkit"
                prefs.edit().putString(PREF_OCR_ENGINE, nombreMotor).apply()
                ocrManager.inicializarMotorSeleccionado()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) {
                // No-op
            }
        }

        // --- Spinner: Idioma para MLKit ---
        val idiomaGuardado = prefs.getString(PREF_MLKIT_LANGUAGE, LANG_SPANISH)
        spinnerIdioma.setSelection(if (idiomaGuardado == LANG_ENGLISH) 1 else 0)

        spinnerIdioma.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: View?, position: Int, id: Long) {
                val lang = if (position == 1) LANG_ENGLISH else LANG_SPANISH
                prefs.edit().putString(PREF_MLKIT_LANGUAGE, lang).apply()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) {
                // No-op
            }
        }

        // ==================== Sección: Escaneo en la nube ====================
        configurarSeccionNube(view)

        return view
    }

    private fun configurarSeccionNube(view: View) {
        val contexto = requireContext()

        val txtSeccionNube = view.findViewById<TextView>(R.id.txtSeccionNube)
        val switchModoNube = view.findViewById<Switch>(R.id.switchModoNube)
        val txtCreditosNube = view.findViewById<TextView>(R.id.txtCreditosNube)
        val txtEstadoActivacion = view.findViewById<TextView>(R.id.txtEstadoActivacion)
        val spinnerMotorNube = view.findViewById<Spinner>(R.id.spinnerMotorNube)
        val btnComprarCreditos = view.findViewById<Button>(R.id.btnComprarCreditos)
        val btnEnviarComprobante = view.findViewById<Button>(R.id.btnEnviarComprobante)
        val btnActualizarCreditos = view.findViewById<Button>(R.id.btnActualizarCreditos)
        val btnCanjearCodigo = view.findViewById<Button>(R.id.btnCanjearCodigo)

        // Aviso de "Próximamente" sobre la sección de nube
        txtSeccionNube.text = contexto.getString(R.string.seccion_nube_proximamente)

        // Deshabilitar todos los controles de la sección nube
        switchModoNube.isEnabled = false
        txtCreditosNube.isEnabled = false
        txtEstadoActivacion.isEnabled = false
        spinnerMotorNube.isEnabled = false
        btnComprarCreditos.isEnabled = false
        btnEnviarComprobante.isEnabled = false
        btnActualizarCreditos.isEnabled = false
        btnCanjearCodigo.isEnabled = false

        // Asegurar que el modo nube quede apagado y no se guarde como activado
        prefs.edit()
            .putBoolean(PREF_MODO_NUBE, false)
            .apply()
        viewModel.setModoNube(false)

        // Cargar estado guardado (solo para mostrar, sin efecto)
        val creditosGuardados = prefs.getInt(PREF_CREDITOS_NUBE, 0)
        txtCreditosNube.text = contexto.getString(R.string.creditos_restantes, creditosGuardados)
        viewModel.setCreditosRestantes(creditosGuardados)

        val estadoGuardado = prefs.getString(
            PREF_ESTADO_ACTIVACION,
            contexto.getString(R.string.activacion_pendiente)
        ) ?: contexto.getString(R.string.activacion_pendiente)
        txtEstadoActivacion.text = estadoGuardado
        viewModel.setEstadoActivacion(estadoGuardado)

        val motorGuardado = prefs.getString(PREF_MOTOR_NUBE, "google") ?: "google"
        spinnerMotorNube.setSelection(if (motorGuardado == "aws") 1 else 0)
        viewModel.setMotorNube(motorGuardado)

        // Spinner motor de la nube (deshabilitado)
        val motoresNube = arrayOf(
            contexto.getString(R.string.motor_google),
            contexto.getString(R.string.motor_aws)
        )
        val adapterMotoresNube = ArrayAdapter(
            contexto,
            android.R.layout.simple_spinner_item,
            motoresNube
        )
        adapterMotoresNube.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerMotorNube.adapter = adapterMotoresNube

        spinnerMotorNube.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>,
                view: View?,
                position: Int,
                id: Long
            ) {
                // Sin efecto: sección deshabilitada
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) {
                // No-op
            }
        }

        // Switch modo en línea (deshabilitado, sin efecto)
        switchModoNube.setOnCheckedChangeListener { _, _ ->
            // Sin efecto: sección deshabilitada
        }

        // Botones deshabilitados (sin efecto)
        btnComprarCreditos.setOnClickListener { }
        btnEnviarComprobante.setOnClickListener { }
        btnActualizarCreditos.setOnClickListener { }
        btnCanjearCodigo.setOnClickListener { }
    }

    private fun refrescarCreditos() {
        val contexto = requireContext()
        val creditos = prefs.getInt(PREF_CREDITOS_NUBE, 0)
        val estado = prefs.getString(
            PREF_ESTADO_ACTIVACION,
            contexto.getString(R.string.activacion_pendiente)
        )
        val txtCreditos = requireView().findViewById<TextView>(R.id.txtCreditosNube)
        val txtEstado = requireView().findViewById<TextView>(R.id.txtEstadoActivacion)
        txtCreditos.text = contexto.getString(R.string.creditos_restantes, creditos)
        txtEstado.text = estado
        viewModel.setCreditosRestantes(creditos)
        viewModel.setEstadoActivacion(estado ?: contexto.getString(R.string.activacion_pendiente))
    }

    private fun mostrarDialogoCanjearCodigo() {
        val contexto = requireContext()

        val entradaCodigo = EditText(contexto).apply {
            hint = contexto.getString(R.string.hint_codigo_activacion)
            setSingleLine(true)
        }
        val entradaFirma = EditText(contexto).apply {
            hint = contexto.getString(R.string.hint_firma)
            setSingleLine(true)
        }

        val contenedor = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            addView(entradaCodigo)
            addView(entradaFirma)
        }

        val alerta = AlertDialog.Builder(contexto)
        alerta.setTitle(R.string.dialogo_canjear_titulo)
        alerta.setMessage(contexto.getString(R.string.dialogo_canjear_mensaje))
        alerta.setView(contenedor)
        alerta.setPositiveButton(contexto.getString(R.string.btn_canjear)) { _, _ ->
            val codigo = entradaCodigo.text.toString().trim()
            val firma = entradaFirma.text.toString().trim()
            if (codigo.isEmpty() || firma.isEmpty()) {
                MaterialAlertDialogBuilder(contexto)
                    .setTitle(contexto.getString(R.string.dialogo_campos_incompletos_titulo))
                    .setMessage(contexto.getString(R.string.dialogo_campos_incompletos_mensaje))
                    .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                    .show()
                return@setPositiveButton
            }
            canjearCodigo(codigo, firma)
        }
        alerta.setNegativeButton(contexto.getString(R.string.btn_cancelar)) { _, _ -> }
        alerta.show()
    }

    private fun canjearCodigo(codigo: String, firma: String) {
        val contexto = requireContext()

        // Validaciones locales rápidas antes de llamar al servidor
        if (RootDetector.esRoot(contexto)) {
            MaterialAlertDialogBuilder(contexto)
                .setTitle(contexto.getString(R.string.error_root_titulo))
                .setMessage(contexto.getString(R.string.error_root_mensaje))
                .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                .show()
            return
        }
        if (DebuggerDetector.modoPeligroso(contexto)) {
            MaterialAlertDialogBuilder(contexto)
                .setTitle(contexto.getString(R.string.error_debugger_titulo))
                .setMessage(contexto.getString(R.string.error_debugger_mensaje))
                .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                .show()
            return
        }
        if (!AppSignatureVerifier.firmaValida(contexto)) {
            MaterialAlertDialogBuilder(contexto)
                .setTitle(contexto.getString(R.string.error_firma_titulo))
                .setMessage(contexto.getString(R.string.error_firma_mensaje))
                .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                .show()
            return
        }

        val androidId = CreditoCliente.obtenerAndroidId(contexto)
        val baseUrl = contexto.getString(R.string.url_servidor_creditos)
        val apiKey = contexto.getString(R.string.api_key_servidor)
        val cliente = CreditoCliente.get(contexto, baseUrl, apiKey)

        lifecycleScope.launch {
            val resultado = cliente.activarCreditos(androidId, codigo, firma)
            when (resultado) {
                is CreditoResult.Ok -> {
                    val resp = resultado.data
                    if (resp.ok) {
                        guardarCreditosActivados(resp.creditos)
                        MaterialAlertDialogBuilder(contexto)
                            .setTitle(contexto.getString(R.string.canje_exitoso_titulo))
                            .setMessage(resp.mensaje)
                            .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                            .show()
                    } else {
                        MaterialAlertDialogBuilder(contexto)
                            .setTitle(contexto.getString(R.string.canje_fallido_titulo))
                            .setMessage(resp.mensaje)
                            .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                            .show()
                    }
                }
                is CreditoResult.Error -> {
                    MaterialAlertDialogBuilder(contexto)
                        .setTitle(contexto.getString(R.string.dialogo_sin_creditos_titulo))
                        .setMessage("${contexto.getString(R.string.error_red)}: ${resultado.mensaje}")
                        .setPositiveButton(contexto.getString(R.string.btn_aceptar)) { _, _ -> }
                        .show()
                }
                else -> { }
            }
        }
    }

    private fun guardarCreditosActivados(cantidad: Int) {
        val contexto = requireContext()
        prefs.edit()
            .putInt(PREF_CREDITOS_NUBE, cantidad)
            .putString(PREF_ESTADO_ACTIVACION, contexto.getString(R.string.activacion_activa))
            .apply()

        // Persistir también en el almacén cifrado local como respaldo redundante.
        CreditosStore.init(contexto)
        CreditosStore.guardar(CreditosStore.CreditosState(nube = cantidad))

        viewModel.setCreditosRestantes(cantidad)
        viewModel.setEstadoActivacion(contexto.getString(R.string.activacion_activa))

        refrescarCreditos()
    }

    fun obtenerIdiomaMlkit(): String {
        return prefs.getString(PREF_MLKIT_LANGUAGE, LANG_SPANISH)!!
    }

    fun obtenerMotorOcr(): String {
        return prefs.getString(PREF_OCR_ENGINE, "mlkit")!!
    }

    fun obtenerModoNube(): Boolean = prefs.getBoolean(PREF_MODO_NUBE, false)
    fun obtenerCreditosNube(): Int = prefs.getInt(PREF_CREDITOS_NUBE, 0)
    fun obtenerEstadoActivacion(): String =
        prefs.getString(PREF_ESTADO_ACTIVACION, "")!!
    fun obtenerMotorNube(): String = prefs.getString(PREF_MOTOR_NUBE, "google")!!

}
