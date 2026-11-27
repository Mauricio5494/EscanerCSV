package com.MGP.escanercsv.credito

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.MGP.escanercsv.R
import com.MGP.escanercsv.EscanerCSVViewModel
import com.MGP.escanercsv.integrity.AppSignatureVerifier
import com.MGP.escanercsv.integrity.DebuggerDetector
import com.MGP.escanercsv.integrity.MemoryEditorDetector
import com.MGP.escanercsv.integrity.RootDetector
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

private const val PREF_MODO_NUBE = "modo_nube"
private const val PREF_CREDITOS_NUBE = "creditos_nube"
private const val PREF_ESTADO_ACTIVACION = "estado_activacion"
private const val PREF_MOTOR_NUBE = "motor_nube"
private const val PREF_DISPOSITIVO_REGISTRADO = "dispositivo_registrado"
private const val PREFS_NAME = "escanercsv_prefs"

/** Evita doble ejecución simultánea de descuento (pulsaciones rápidas). */
private val descuentoEnVuelo = AtomicBoolean(false)

/**
 * Helper que valida las condiciones de integridad y el saldo de créditos antes
 * de permitir una exportación en la nube (Google Document AI / AWS Textract).
 *
 * El servidor (laptop del usuario con MySQL) es la fuente de verdad: antes de
 * descontar se consulta el saldo real y luego se descuenta de forma atómica.
 * El servidor registra automáticamente el dispositivo con 0 créditos si es la
 * primera vez que se conecta.
 */
object ValidacionCreditosNube {

    fun prefs(contexto: Context): SharedPreferences =
        contexto.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Todas las defensas locales deben pasar para permitir el modo en línea. */
    fun condicionesOK(contexto: Context): Boolean {
        return !RootDetector.esRoot(contexto)
            && !DebuggerDetector.modoPeligroso(contexto)
            && AppSignatureVerifier.firmaValida(contexto)
            && !MemoryEditorDetector.detectar()
    }

    /** Saldo de créditos leído del almacén local cifrado (caché rápida). */
    fun saldoLocal(contexto: Context): Int {
        CreditosStore.init(contexto)
        return CreditosStore.obtenerSaldoNube()
    }

    /**
     * Ejecuta [accion] solo si corresponde.
     * - Modo sin conexión: ejecuta directamente (gratis, sin descuento).
     * - Modo en línea: valida integridad, registra el dispositivo en el servidor
     *   si es la primera vez, pide confirmación de descuento, verifica saldo en
     *   el servidor, descuenta 1 crédito atómicamente y, solo si todo sale bien,
     *   ejecuta [accion].
     */
    fun Fragment.ejecutarConCreditoNube(
        viewModel: EscanerCSVViewModel,
        accion: () -> Unit
    ) {
        val contexto = requireContext()
        val prefs = prefs(contexto)
        val modoNube = prefs.getBoolean(PREF_MODO_NUBE, false)

        if (!modoNube) {
            accion()
            return
        }

        if (!condicionesOK(contexto)) {
            AlertDialog.Builder(contexto)
                .setTitle("Sin acceso a la nube")
                .setMessage("No se puede exportar en la nube desde este dispositivo")
                .setPositiveButton("Aceptar") { _, _ -> }
                .show()
            return
        }

        val androidId = CreditoCliente.obtenerAndroidId(contexto)
        val baseUrl = contexto.getString(R.string.url_servidor_creditos)
        val apiKey = contexto.getString(R.string.api_key_servidor)
        val cliente = CreditoCliente.get(contexto, baseUrl, apiKey)

        viewModel.viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // Registrar el dispositivo en el servidor si es la primera vez,
                // y obtener su saldo real (fuente de verdad).
                val resultadoSaldo = cliente.obtenerSaldo(androidId)

                requireActivity().runOnUiThread {
                    when (resultadoSaldo) {
                        is CreditoResult.Ok<*> -> {
                            val resp = (resultadoSaldo as CreditoResult.Ok<SaldoResponse>).data
                            // Marcar como registrado y guardar saldo localmente.
                            prefs.edit()
                                .putInt(PREF_CREDITOS_NUBE, resp.creditos)
                                .putBoolean(PREF_DISPOSITIVO_REGISTRADO, true)
                                .apply()
                            CreditosStore.init(contexto)
                            CreditosStore.guardar(
                                CreditosStore.CreditosState(nube = resp.creditos)
                            )
                            viewModel.setCreditosRestantes(resp.creditos)
                            viewModel.setEstadoActivacion(
                                if (resp.activo) contexto.getString(R.string.activacion_activa)
                                else contexto.getString(R.string.activacion_sin_creditos)
                            )

                            if (resp.creditos <= 0 || !resp.activo) {
                                AlertDialog.Builder(contexto)
                                    .setTitle("Sin créditos disponibles")
                                    .setMessage(
                                        "Tu dispositivo está registrado pero no tiene créditos. " +
                                        "Compra créditos y envía el comprobante al dueño para que los active."
                                    )
                                    .setPositiveButton(R.string.btn_abrir_paypal) { _, _ ->
                                        val url = contexto.getString(R.string.url_paypal)
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        contexto.startActivity(intent)
                                    }
                                    .setNegativeButton(R.string.btn_seguir_sin_conexion) { _, _ ->
                                        prefs.edit().putBoolean(PREF_MODO_NUBE, false).apply()
                                        viewModel.setModoNube(false)
                                        accion()
                                    }
                                    .show()
                                return@runOnUiThread
                            }

                            // Tiene créditos: mostrar confirmación de descuento.
                            val motor = prefs.getString(PREF_MOTOR_NUBE, "google")
                            val motorNombre = if (motor == "aws") "AWS Textract" else "Google Document AI"

                            val alerta = AlertDialog.Builder(contexto)
                            alerta.setTitle(R.string.dialogo_confirmacion_titulo)
                            alerta.setMessage(
                                contexto.getString(
                                    R.string.dialogo_confirmacion_mensaje,
                                    resp.creditos - 1,
                                    motorNombre
                                )
                            )
                            alerta.setPositiveButton(R.string.btn_continuar) { _, _ ->
                                descontarYEjecutar(
                                    contexto, requireActivity(), viewModel, prefs,
                                    resp.creditos, motorNombre, androidId, cliente, accion
                                )
                            }
                            alerta.setNeutralButton(R.string.btn_cambiar_offline) { _, _ ->
                                prefs.edit().putBoolean(PREF_MODO_NUBE, false).apply()
                                viewModel.setModoNube(false)
                                accion()
                            }
                            alerta.setNegativeButton(R.string.btn_cancelar) { _, _ -> }
                            alerta.show()
                        }
                        is CreditoResult.Error -> {
                            AlertDialog.Builder(contexto)
                                .setTitle("Error de conexión")
                                .setMessage("${contexto.getString(R.string.error_red)}: ${resultadoSaldo.mensaje}")
                                .setPositiveButton("Aceptar") { _, _ ->
                                    prefs.edit().putBoolean(PREF_MODO_NUBE, false).apply()
                                    viewModel.setModoNube(false)
                                    accion()
                                }
                                .show()
                        }
                        else -> { }
                    }
                }
            }
        }
    }

    private fun descontarYEjecutar(
        contexto: Context,
        actividad: FragmentActivity,
        viewModel: EscanerCSVViewModel,
        prefs: SharedPreferences,
        creditos: Int,
        motorNombre: String,
        androidId: String,
        cliente: CreditoCliente,
        accion: () -> Unit
    ) {
        // Evita doble débito por pulsaciones rápidas.
        if (!descuentoEnVuelo.compareAndSet(false, true)) {
            Toast.makeText(
                contexto,
                "Ya hay una exportación en curso",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        viewModel.viewModelScope.launch {
            try {
                // Descontar 1 crédito atómicamente en el servidor
                val descontar = cliente.descontarCredito(androidId)
                when (descontar) {
                    is CreditoResult.Ok<*> -> {
                        val resp = (descontar as CreditoResult.Ok<DescontarResponse>).data
                        if (resp.ok) {
                            val nuevos = resp.creditosRestantes
                            prefs.edit()
                                .putInt(PREF_CREDITOS_NUBE, nuevos)
                                .putString(
                                    PREF_ESTADO_ACTIVACION,
                                    contexto.getString(R.string.activacion_activa)
                                )
                                .apply()
                            CreditosStore.init(contexto)
                            CreditosStore.guardar(
                                CreditosStore.CreditosState(nube = nuevos)
                            )
                            viewModel.setCreditosRestantes(nuevos)
                            viewModel.setEstadoActivacion(
                                contexto.getString(R.string.activacion_activa)
                            )
                            Toast.makeText(
                                contexto,
                                contexto.getString(
                                    R.string.exito_exportacion_nube,
                                    motorNombre,
                                    nuevos
                                ),
                                Toast.LENGTH_LONG
                            ).show()
                            accion()
                        } else {
                            AlertDialog.Builder(contexto)
                                .setTitle("Sin créditos")
                                .setMessage(resp.mensaje)
                                .setPositiveButton("Aceptar") { _, _ -> }
                                .show()
                        }
                    }
                    is CreditoResult.Error -> {
                        AlertDialog.Builder(contexto)
                            .setTitle("Error de conexión")
                            .setMessage("${contexto.getString(R.string.error_red)}: ${descontar.mensaje}")
                            .setPositiveButton("Aceptar") { _, _ -> }
                            .show()
                    }
                    else -> { }
                }
            } finally {
                descuentoEnVuelo.set(false)
            }
        }
    }

    private fun mostrarSinCreditos(contexto: Context) {
        val url = contexto.getString(R.string.url_paypal)
        val alerta = AlertDialog.Builder(contexto)
        alerta.setTitle(R.string.dialogo_sin_creditos_titulo)
        alerta.setMessage(contexto.getString(R.string.dialogo_sin_creditos_mensaje, url))
        alerta.setPositiveButton(R.string.btn_abrir_paypal) { _, _ ->
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
            contexto.startActivity(intent)
        }
        alerta.setNegativeButton(R.string.btn_seguir_sin_conexion) { _, _ -> }
        alerta.show()
    }
}
