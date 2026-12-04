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

    // URI del PDF cargado (para procesar páginas individuales)
    private val _uriPdf = MutableLiveData<Uri?>(null)
    val uriPdf = _uriPdf as MutableLiveData<Uri?>

    // Página actual del PDF (0-based)
    private val _paginaActualPdf = MutableLiveData<Int>(0)
    val paginaActualPdf = _paginaActualPdf as MutableLiveData<Int>

    // Total de páginas del PDF
    private val _totalPaginasPdf = MutableLiveData<Int>(0)
    val totalPaginasPdf = _totalPaginasPdf as MutableLiveData<Int>

    // Nombre del archivo PDF
    private val _nombreArchivoPdf = MutableLiveData<String>("")
    val nombreArchivoPdf = _nombreArchivoPdf as MutableLiveData<String>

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

    /** Establece el estado del PDF cargado (URI, nombre, total de páginas). */
    fun setEstadoPdf(uri: Uri?, nombre: String, totalPaginas: Int) {
        _uriPdf.value = uri
        _nombreArchivoPdf.value = nombre
        _totalPaginasPdf.value = totalPaginas
        _paginaActualPdf.value = 0
    }

    /** Avanza a la siguiente página del PDF si existe. */
    fun siguientePaginaPdf() {
        val actual = _paginaActualPdf.value
        val total = _totalPaginasPdf.value
        if (actual != null && total != null && actual + 1 < total) {
            _paginaActualPdf.value = actual + 1
        }
    }

    /** Retrocede a la página anterior del PDF si existe. */
    fun paginaAnteriorPdf() {
        val actual = _paginaActualPdf.value
        if (actual != null && actual > 0) {
            _paginaActualPdf.value = actual - 1
        }
    }

    /** Salta a una página específica del PDF (0-based, dentro de rango). */
    fun irAPaginaPdf(pagina: Int) {
        val total = _totalPaginasPdf.value
        if (total != null && pagina in 0 until total) {
            _paginaActualPdf.value = pagina
        }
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
        _uriPdf.value = null
        _nombreArchivoPdf.value = ""
        _paginaActualPdf.value = 0
        _totalPaginasPdf.value = 0
    }
}
