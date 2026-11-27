package com.MGP.escanercsv

import android.net.Uri
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.MGP.escanercsv.tabla.estilo.EstiloTabla

class EscanerCSVViewModel : ViewModel() {

    // Estado del texto detectado (persiste al rotar pantalla o al volver de otra app)
    private val _textoDetectado = MutableLiveData<String>("")
    val textoDetectado = _textoDetectado as MutableLiveData<String>

    // Estilo de tabla detectado de la imagen (colores, anchos, altos, espaciado)
    private val _estiloTabla = MutableLiveData<EstiloTabla>(EstiloTabla())
    val estiloTabla = _estiloTabla as MutableLiveData<EstiloTabla>

    // URI de la imagen procesada (persiste al rotar pantalla o al volver de otra app)
    private val _uriImagen = MutableLiveData<Uri?>(null)
    val uriImagen = _uriImagen as MutableLiveData<Uri?>

    // Nombre del archivo de imagen (persiste al rotar pantalla o al volver de otra app)
    private val _nombreArchivo = MutableLiveData<String>("")
    val nombreArchivo = _nombreArchivo as MutableLiveData<String>

    // Créditos de escaneo en la nube (expuestos como LiveData de solo lectura)
    private val _creditosRestantes = MutableLiveData<Int>(0)
    val creditosRestantes: MutableLiveData<Int> = _creditosRestantes

    // Estado de activación del modo en línea
    private val _estadoActivacion = MutableLiveData<String>("pendiente de pago")
    val estadoActivacion: MutableLiveData<String> = _estadoActivacion

    // Motor elegido para la nube ("google" o "aws")
    private val _motorNube = MutableLiveData<String>("google")
    val motorNube: MutableLiveData<String> = _motorNube

    // Modo en línea activado o no
    private val _modoNube = MutableLiveData<Boolean>(false)
    val modoNube: MutableLiveData<Boolean> = _modoNube

    fun setEstado(texto: String, uri: Uri?, nombre: String) {
        _textoDetectado.value = texto
        _uriImagen.value = uri
        _nombreArchivo.value = nombre
    }

    fun setEstiloTabla(estilo: EstiloTabla) {
        _estiloTabla.value = estilo
    }

    fun setCreditosRestantes(cantidad: Int) {
        _creditosRestantes.value = cantidad
    }

    fun setEstadoActivacion(estado: String) {
        _estadoActivacion.value = estado
    }

    fun setMotorNube(motor: String) {
        _motorNube.value = motor
    }

    fun setModoNube(activado: Boolean) {
        _modoNube.value = activado
    }

    fun limpiarEstado() {
        _textoDetectado.value = ""
        _estiloTabla.value = EstiloTabla()
        _uriImagen.value = null
        _nombreArchivo.value = ""
    }
}
