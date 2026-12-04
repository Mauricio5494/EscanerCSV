package com.MGP.escanercsv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

class CropActivity : AppCompatActivity() {

    private lateinit var imgACortar: VistaImagenConZoom
    private lateinit var btnAceptar: TextView
    private lateinit var btnCancelar: TextView
    private lateinit var txtInfo: TextView
    private lateinit var vistaMascara: VistaMascaraRecorte
    private lateinit var cuadrillaTercios: VistaCuadrillaTercios
    private lateinit var containerLineas: FrameLayout
    private lateinit var vistaLupa: VistaLupa
    private lateinit var manijaSI: View
    private lateinit var manijaSD: View
    private lateinit var manijaII: View
    private lateinit var manijaID: View
    private lateinit var manijaBordeSuperior: View
    private lateinit var manijaBordeInferior: View
    private lateinit var manijaBordeIzquierda: View
    private lateinit var manijaBordeDerecha: View
    private lateinit var btnIzquierda: ImageButton
    private lateinit var btnDerecha: ImageButton
    private lateinit var btnRecorteAuto: ImageButton
    private lateinit var btnTodo: ImageButton

    // Botón opcional: activar bitmapeado (preprocesamiento) después del recorte
    private lateinit var btnActivarBitmapeado: TextView
    private var bitmapRecortado: Bitmap? = null

    private var uriOriginal: Uri? = null
    private var bitmapOriginal: Bitmap? = null
    private var esHojaCalculo = false

    // Las 4 líneas del marco del recorte
    private lateinit var lineas: Array<View>

    // Manija que se está arrastrando
    private var manijaActiva: Int = -1

    companion object {
        private const val MANIJA_SI = 0
        private const val MANIJA_SD = 1
        private const val MANIJA_II = 2
        private const val MANIJA_ID = 3
        private const val MANIJA_BORDE_SUPERIOR = 4
        private const val MANIJA_BORDE_INFERIOR = 5
        private const val MANIJA_BORDE_IZQUIERDA = 6
        private const val MANIJA_BORDE_DERECHA = 7

        private const val CODIGO_BITMAPEADO = 200
    }

    // Aspect ratio fijo para tablas (16:9 = ancho/alto)
    private val ASPECTO_TABLA = 16f / 9f
    private var aspectoFijo = false

    // Configuración del magnifier (lupa)
    private val TAMANO_LUPA_DP = 180f
    private val OFFSET_LUPA_DP = 20f
    private val RADIO_REGION_IMAGEN = 60f

    // Escala base entre imagen mostrada y imagen original (sin zoom del usuario)
    private var escalaPantalla = 1f
    private var offsetXPantalla = 0f
    private var offsetYPantalla = 0f

    // Zoom y pan del usuario
    private var escalaZoom = 1f
    private var offsetPanX = 0f
    private var offsetPanY = 0f

    // Posición absoluta del ImageView en pantalla
    private var imgLeft = 0
    private var imgTop = 0

    // Gesture detectors para zoom y pan
    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var gestureDetector: GestureDetector
    private var puntoAnterior = PointF()
    private var enModoPan = false

    // Coordenadas de cada esquina en espacio de pantalla (relativas al contenedor)
    private var xSI = 0f
    private var ySI = 0f
    private var xSD = 0f
    private var ySD = 0f
    private var xII = 0f
    private var yII = 0f
    private var xID = 0f
    private var yID = 0f

    // Offset de toque inicial por manija (para evitar salto al empezar a arrastrar)
    private var touchOffsetX = 0f
    private var touchOffsetY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crop)

        imgACortar = findViewById(R.id.imgACortar)
        btnAceptar = findViewById(R.id.btnAceptar)
        btnCancelar = findViewById(R.id.btnCancelar)
        txtInfo = findViewById(R.id.txtInfo)
        vistaMascara = findViewById(R.id.vistaMascara)
        cuadrillaTercios = findViewById(R.id.cuadrillaTercios)
        containerLineas = findViewById(R.id.containerLineas)
        vistaLupa = findViewById(R.id.vistaLupa)
        manijaSI = findViewById(R.id.manijaSuperiorIzquierda)
        manijaSD = findViewById(R.id.manijaSuperiorDerecha)
        manijaII = findViewById(R.id.manijaInferiorIzquierda)
        manijaID = findViewById(R.id.manijaInferiorDerecha)
        manijaBordeSuperior = findViewById(R.id.manijaBordeSuperior)
        manijaBordeInferior = findViewById(R.id.manijaBordeInferior)
        manijaBordeIzquierda = findViewById(R.id.manijaBordeIzquierda)
        manijaBordeDerecha = findViewById(R.id.manijaBordeDerecha)
        btnIzquierda = findViewById(R.id.btnIzquierda)
        btnDerecha = findViewById(R.id.btnDerecha)
        btnRecorteAuto = findViewById(R.id.btnRecorteAuto)
        btnTodo = findViewById(R.id.btnTodo)

        btnActivarBitmapeado = findViewById(R.id.btnActivarBitmapeado)
        btnActivarBitmapeado.setOnClickListener {
            if (bitmapRecortado != null) {
                guardarRecorteYLanzarBitmapeado()
            }
        }

        uriOriginal = intent.getParcelableExtra("uriImagen")
        aspectoFijo = intent.getBooleanExtra("aspectoFijo", false)
        esHojaCalculo = intent.getBooleanExtra("esHojaCalculo", false)

        if (uriOriginal == null) {
            Toast.makeText(this, R.string.activity_crop_error_no_imagen, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        bitmapOriginal = cargarBitmapDesdeUri(uriOriginal!!) ?: run {
            Toast.makeText(this, R.string.activity_crop_error_cargar_imagen, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        if (esHojaCalculo) {
            mostrarTutorialSiEsNecesario()
        }

        imgACortar.setImageBitmap(bitmapOriginal)

        // Detectores de gestos
        scaleDetector = ScaleGestureDetector(this, ScaleListener())
        gestureDetector = GestureDetector(this, TapListener())

        imgACortar.setOnTouchListener { _, evento ->
            scaleDetector.onTouchEvent(evento)
            gestureDetector.onTouchEvent(evento)
            when (evento.action) {
                MotionEvent.ACTION_DOWN -> {
                    puntoAnterior.set(evento.rawX, evento.rawY)
                    enModoPan = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = evento.rawX - puntoAnterior.x
                    val dy = evento.rawY - puntoAnterior.y
                    val umbral = 10f * resources.displayMetrics.density
                    if (!scaleDetector.isInProgress && (kotlin.math.abs(dx) > umbral || kotlin.math.abs(dy) > umbral)) {
                        enModoPan = true
                        hacerPan(dx, dy)
                    }
                    puntoAnterior.set(evento.rawX, evento.rawY)
                    true
                }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }

        // Crear las 4 líneas del marco
        lineas = Array(4) { View(this@CropActivity) }
        for (i in 0 until 4) {
            lineas[i].background = ColorDrawable(Color.WHITE)
            containerLineas.addView(lineas[i])
        }

        // Configurar lupa
        val densidad = resources.displayMetrics.density
        val tamanoLupaPx = (TAMANO_LUPA_DP * densidad).toInt()
        vistaLupa = findViewById(R.id.vistaLupa) as VistaLupa
        vistaLupa.setBitmap(bitmapOriginal)
        vistaLupa.setTamano(tamanoLupaPx.toFloat(), tamanoLupaPx.toFloat())
        vistaLupa.visibility = View.INVISIBLE

        // Configurar recorte inicial una vez que el ImageView tenga dimensiones
        imgACortar.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (imgACortar.width == 0 || imgACortar.height == 0) return true
                imgACortar.viewTreeObserver.removeOnPreDrawListener(this)
                calcularEscalaYPantalla()
                configurarAreaRecorteInicial()
                aplicarTransformacionVista()
                return true
            }
        })

        btnAceptar.setOnClickListener {
            if (bitmapRecortado != null) {
                // Ya se aplicó el recorte, finalizar con el resultado
                finalizarConRecorte()
            } else {
                aplicarRecorte()
            }
        }

        btnCancelar.setOnClickListener {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }

        // Manijas de esquinas
        configurarManija(manijaSI, MANIJA_SI)
        configurarManija(manijaSD, MANIJA_SD)
        configurarManija(manijaII, MANIJA_II)
        configurarManija(manijaID, MANIJA_ID)

        // Manijas de bordes
        configurarManijaBorde(manijaBordeSuperior, MANIJA_BORDE_SUPERIOR)
        configurarManijaBorde(manijaBordeInferior, MANIJA_BORDE_INFERIOR)
        configurarManijaBorde(manijaBordeIzquierda, MANIJA_BORDE_IZQUIERDA)
        configurarManijaBorde(manijaBordeDerecha, MANIJA_BORDE_DERECHA)

        // Acciones rápidas
        btnIzquierda.setOnClickListener { aplicarRecorteRapido("izquierda") }
        btnDerecha.setOnClickListener { aplicarRecorteRapido("derecha") }
        btnRecorteAuto.setOnClickListener { aplicarRecorteAuto() }
        btnTodo.setOnClickListener { aplicarRecorteTodo() }

        // Mostrar información inicial
        actualizarInfo()
    }

    private fun hacerPan(dx: Float, dy: Float) {
        offsetPanX += dx
        offsetPanY += dy

        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()
        if (bitmapOriginal != null) {
            val anchoMostrado = bitmapOriginal!!.width * escalaPantalla * escalaZoom
            val altoMostrado = bitmapOriginal!!.height * escalaPantalla * escalaZoom
            val panLimiteX = if (anchoMostrado > anchoView) (anchoMostrado - anchoView) / 2f else 0f
            val panLimiteY = if (altoMostrado > altoView) (altoMostrado - altoView) / 2f else 0f
            offsetPanX = offsetPanX.coerceIn(-panLimiteX, panLimiteX)
            offsetPanY = offsetPanY.coerceIn(-panLimiteY, panLimiteY)
        }

        aplicarTransformacionVista()
    }

    private fun aplicarZoom(factor: Float, centroX: Float, centroY: Float) {
        val nuevaEscala = (escalaZoom * factor).coerceIn(1f, 4f)
        if (nuevaEscala == escalaZoom) return

        val escalaAnterior = escalaZoom
        escalaZoom = nuevaEscala

        val cx = centroX - imgLeft - offsetXPantalla
        val cy = centroY - imgTop - offsetYPantalla

        offsetPanX = cx - (cx - offsetPanX) * (nuevaEscala / escalaAnterior)
        offsetPanY = cy - (cy - offsetPanY) * (nuevaEscala / escalaAnterior)

        aplicarTransformacionVista()
    }

    private fun resetearZoom() {
        escalaZoom = 1f
        offsetPanX = 0f
        offsetPanY = 0f
        aplicarTransformacionVista()
    }

    private fun calcularEscalaYPantalla() {
        val imageView = imgACortar
        val anchoView = imageView.width
        val altoView = imageView.height

        if (anchoView == 0 || altoView == 0 || bitmapOriginal == null) return

        val escalaX = anchoView.toFloat() / bitmapOriginal!!.width
        val escalaY = altoView.toFloat() / bitmapOriginal!!.height
        escalaPantalla = min(escalaX, escalaY)

        val anchoMostrado = bitmapOriginal!!.width * escalaPantalla
        val altoMostrado = bitmapOriginal!!.height * escalaPantalla

        offsetXPantalla = (anchoView - anchoMostrado) / 2
        offsetYPantalla = (altoView - altoMostrado) / 2

        val pos = IntArray(2)
        imageView.getLocationOnScreen(pos)
        imgLeft = pos[0]
        imgTop = pos[1]
    }

    private fun aplicarTransformacionVista() {
        val escalaTotal = escalaPantalla * escalaZoom
        imgACortar.aplicarTransformacion(escalaTotal, offsetXPantalla + offsetPanX, offsetYPantalla + offsetPanY)
    }

    private fun posicionarLupa(xPantalla: Float, yPantalla: Float, xRelativo: Float, yRelativo: Float) {
        val densidad = resources.displayMetrics.density
        val tamanoLupaPx = (TAMANO_LUPA_DP * densidad).toInt()
        val offsetLupaPx = (OFFSET_LUPA_DP * densidad).toInt()

        var xLupa = xPantalla - imgLeft
        var yLupa = yPantalla - imgTop

        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()

        if (xRelativo < anchoView / 2f) {
            xLupa = xRelativo + offsetLupaPx
        } else {
            xLupa = xRelativo - tamanoLupaPx - offsetLupaPx
        }

        if (yRelativo < altoView / 2f) {
            yLupa = yRelativo + offsetLupaPx
        } else {
            yLupa = yRelativo - tamanoLupaPx - offsetLupaPx
        }

        val maxX = anchoView - tamanoLupaPx
        val maxY = altoView - tamanoLupaPx
        xLupa = xLupa.coerceIn(0f, maxX.coerceAtLeast(0f))
        yLupa = yLupa.coerceIn(0f, maxY.coerceAtLeast(0f))

        vistaLupa.x = xLupa
        vistaLupa.y = yLupa
        vistaLupa.visibility = View.VISIBLE
        vistaLupa.invalidate()
    }

    private fun configurarManija(vista: View, tipo: Int) {
        vista.setOnTouchListener { _, evento ->
            when (evento.action) {
                MotionEvent.ACTION_DOWN -> {
                    manijaActiva = tipo
                    vista.setBackgroundResource(R.drawable.crop_handle_active)
                    // Capturar offset entre el centro del grabber y el punto del toque
                    touchOffsetX = vista.x + vista.width / 2f - evento.rawX
                    touchOffsetY = vista.y + vista.height / 2f - evento.rawY
                    mostrarLupa(evento.rawX, evento.rawY)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (manijaActiva == tipo) {
                        // Aplicar offset para que el grabber siga al dedo sin saltar
                        val xConOffset = evento.rawX + touchOffsetX
                        val yConOffset = evento.rawY + touchOffsetY
                        manejarArrastre(xConOffset, yConOffset)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    manijaActiva = -1
                    vista.setBackgroundResource(R.drawable.crop_handle_circle)
                    ocultarLupa()
                    true
                }
                else -> false
            }
        }
    }

    private fun configurarManijaBorde(vista: View, tipo: Int) {
        vista.setOnTouchListener { _, evento ->
            when (evento.action) {
                MotionEvent.ACTION_DOWN -> {
                    manijaActiva = tipo
                    vista.setBackgroundResource(R.drawable.crop_handle_active)
                    touchOffsetX = vista.x + vista.width / 2f - evento.rawX
                    touchOffsetY = vista.y + vista.height / 2f - evento.rawY
                    mostrarLupa(evento.rawX, evento.rawY)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (manijaActiva == tipo) {
                        val xConOffset = evento.rawX + touchOffsetX
                        val yConOffset = evento.rawY + touchOffsetY
                        manejarArrastreBorde(xConOffset, yConOffset)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    manijaActiva = -1
                    vista.setBackgroundResource(R.drawable.crop_handle_edge)
                    ocultarLupa()
                    true
                }
                else -> false
            }
        }
    }

    private fun configurarAreaRecorteInicial() {
        if (bitmapOriginal == null) return

        val anchoView = imgACortar.width
        val altoView = imgACortar.height
        if (anchoView == 0 || altoView == 0) return
        val anchoImagen = bitmapOriginal!!.width.toFloat()
        val altoImagen = bitmapOriginal!!.height.toFloat()

        val izquierdaImg: Int
        val arribaImg: Int
        var anchoRecorteImg: Int
        val altoRecorteImg: Int

        if (aspectoFijo) {
            anchoRecorteImg = (anchoImagen * 0.7f).toInt()
            altoRecorteImg = (anchoRecorteImg / ASPECTO_TABLA).toInt().coerceAtMost(altoImagen.toInt())
            val anchoAjustado = (altoRecorteImg * ASPECTO_TABLA).toInt().coerceAtMost(anchoImagen.toInt())
            anchoRecorteImg = anchoAjustado

            izquierdaImg = ((anchoImagen - anchoRecorteImg) / 2).toInt()
            arribaImg = ((altoImagen - altoRecorteImg) / 2).toInt()
        } else {
            anchoRecorteImg = (anchoImagen * 0.7f).toInt()
            altoRecorteImg = (altoImagen * 0.6f).toInt()

            izquierdaImg = ((anchoImagen - anchoRecorteImg) / 2).toInt()
            arribaImg = ((altoImagen - altoRecorteImg) / 2).toInt()
        }

        val escala = escalaPantalla
        val offX = offsetXPantalla
        val offY = offsetYPantalla

        xSI = (izquierdaImg * escala + offX).toFloat()
        ySI = (arribaImg * escala + offY).toFloat()
        xSD = ((izquierdaImg + anchoRecorteImg) * escala + offX).toFloat()
        ySD = (arribaImg * escala + offY).toFloat()
        xII = (izquierdaImg * escala + offX).toFloat()
        yII = ((arribaImg + altoRecorteImg) * escala + offY).toFloat()
        xID = ((izquierdaImg + anchoRecorteImg) * escala + offX).toFloat()
        yID = ((arribaImg + altoRecorteImg) * escala + offY).toFloat()

        actualizarTodo()
    }

    private fun manejarArrastre(xPantalla: Float, yPantalla: Float) {
        if (bitmapOriginal == null) return

        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()

        when (manijaActiva) {
            MANIJA_SI -> {
                xSI = xPantalla.coerceIn(0f, xSD)
                ySI = yPantalla.coerceIn(0f, yII)
                // Acoplar para mantener rectangulo: borde izquierdo y superior
                xII = xSI
                ySD = ySI
            }
            MANIJA_SD -> {
                xSD = xPantalla.coerceIn(xSI, anchoView)
                ySD = yPantalla.coerceIn(0f, yII)
                // Acoplar para mantener rectangulo: borde derecho y superior
                xID = xSD
                ySI = ySD
            }
            MANIJA_II -> {
                xII = xPantalla.coerceIn(0f, xID)
                yII = yPantalla.coerceIn(ySI, altoView)
                // Acoplar para mantener rectangulo: borde izquierdo y inferior
                xSI = xII
                yID = yII
            }
            MANIJA_ID -> {
                xID = xPantalla.coerceIn(xSI, anchoView)
                yID = yPantalla.coerceIn(ySI, altoView)
                // Acoplar para mantener rectangulo: borde derecho y inferior
                xSD = xID
                yII = yID
            }
            else -> { }
        }

        actualizarTodo()

        val (centroImgX, centroImgY) = pantallaAAImagen(xPantalla, yPantalla)
        vistaLupa.setCentroImagen(centroImgX.toFloat(), centroImgY.toFloat())

        val xRelativoLupa = xPantalla - imgLeft - offsetPanX
        val yRelativoLupa = yPantalla - imgTop - offsetPanY
        posicionarLupa(xPantalla, yPantalla, xRelativoLupa, yRelativoLupa)
    }

    private fun manejarArrastreBorde(xPantalla: Float, yPantalla: Float) {
        if (bitmapOriginal == null) return

        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()

        when (manijaActiva) {
            MANIJA_BORDE_SUPERIOR -> {
                ySI = yPantalla.coerceIn(0f, yID.coerceAtLeast(0f))
                ySD = ySI
            }
            MANIJA_BORDE_INFERIOR -> {
                yII = yPantalla.coerceIn(ySI.coerceAtMost(altoView), altoView)
                yID = yII
            }
            MANIJA_BORDE_IZQUIERDA -> {
                xSI = xPantalla.coerceIn(0f, xID.coerceAtLeast(0f))
                xII = xSI
            }
            MANIJA_BORDE_DERECHA -> {
                xSD = xPantalla.coerceIn(xSI.coerceAtMost(anchoView), anchoView)
                xID = xSD
            }
        }

        actualizarTodo()

        val (centroImgX, centroImgY) = pantallaAAImagen(xPantalla, yPantalla)
        vistaLupa.setCentroImagen(centroImgX.toFloat(), centroImgY.toFloat())

        val xRelativoLupa = xPantalla - imgLeft - offsetPanX
        val yRelativoLupa = yPantalla - imgTop - offsetPanY
        posicionarLupa(xPantalla, yPantalla, xRelativoLupa, yRelativoLupa)
    }

    private fun mostrarLupa(xPantalla: Float, yPantalla: Float) {
        if (bitmapOriginal == null) return

        val (centroImgX, centroImgY) = pantallaAAImagen(xPantalla, yPantalla)
        vistaLupa.setCentroImagen(centroImgX.toFloat(), centroImgY.toFloat())

        val xRelativoLupa = xPantalla - imgLeft - offsetPanX
        val yRelativoLupa = yPantalla - imgTop - offsetPanY
        posicionarLupa(xPantalla, yPantalla, xRelativoLupa, yRelativoLupa)
    }

    private fun ocultarLupa() {
        vistaLupa.visibility = View.INVISIBLE
    }

    private fun pantallaAAImagen(xPantalla: Float, yPantalla: Float): Pair<Int, Int> {
        if (bitmapOriginal == null) return Pair(0, 0)

        val escalaTotal = escalaPantalla * escalaZoom

        val xRelativoImagen = (xPantalla - offsetXPantalla - offsetPanX) / escalaTotal
        val yRelativoImagen = (yPantalla - offsetYPantalla - offsetPanY) / escalaTotal

        return Pair(
            xRelativoImagen.coerceIn(0f, bitmapOriginal!!.width.toFloat()).toInt(),
            yRelativoImagen.coerceIn(0f, bitmapOriginal!!.height.toFloat()).toInt()
        )
    }

    private fun rectanguloRecorteImagen(): Rect {
        val (izqImg, arrImg) = pantallaAAImagen(minOf(xSI, xII), minOf(ySI, ySD))
        val (derImg, abjImg) = pantallaAAImagen(maxOf(xSD, xID), maxOf(yII, yID))

        val anchoMax = bitmapOriginal!!.width
        val altoMax = bitmapOriginal!!.height

        return Rect(
            izqImg.coerceIn(0, anchoMax),
            arrImg.coerceIn(0, altoMax),
            derImg.coerceIn(0, anchoMax),
            abjImg.coerceIn(0, altoMax)
        )
    }

    private fun actualizarTodo() {
        if (bitmapOriginal == null) return

        val imageView = imgACortar
        val anchoView = imageView.width
        val altoView = imageView.height

        if (anchoView == 0 || altoView == 0) {
            imageView.post { actualizarTodo() }
            return
        }

        // 1. Actualizar la máscara con el cuadrilátero de las 4 esquinas
        val esquinas = arrayOf(
            PointF(xSI, ySI),
            PointF(xSD, ySD),
            PointF(xID, yID),
            PointF(xII, yII)
        )
        vistaMascara.definirEsquinas(esquinas)

        // 2. Actualizar las 4 líneas: SI→SD→ID→II→SI
        actualizarLinea(lineas[0], xSI, ySI, xSD, ySD) // arriba
        actualizarLinea(lineas[1], xSD, ySD, xID, yID) // derecha
        actualizarLinea(lineas[2], xID, yID, xII, yII) // abajo
        actualizarLinea(lineas[3], xII, yII, xSI, ySI) // izquierda

        // 3. Posicionar manijas de esquina
        val mitadManija = 16f
        manijaSI.x = xSI - mitadManija
        manijaSI.y = ySI - mitadManija
        manijaSD.x = xSD - mitadManija
        manijaSD.y = ySD - mitadManija
        manijaII.x = xII - mitadManija
        manijaII.y = yII - mitadManija
        manijaID.x = xID - mitadManija
        manijaID.y = yID - mitadManija

        // 4. Posicionar manijas de bordes medios
        manijaBordeSuperior.x = (xSI + xSD) / 2f - 16f
        manijaBordeSuperior.y = ySI - 8f
        manijaBordeInferior.x = (xII + xID) / 2f - 16f
        manijaBordeInferior.y = yII - 8f
        manijaBordeIzquierda.x = xSI - 8f
        manijaBordeIzquierda.y = (ySI + yII) / 2f - 16f
        manijaBordeDerecha.x = xSD - 8f
        manijaBordeDerecha.y = (ySD + yID) / 2f - 16f

        actualizarInfo()
    }

    private fun actualizarLinea(linea: View, x1: Float, y1: Float, x2: Float, y2: Float) {
        val largo = kotlin.math.hypot(x2 - x1, y2 - y1).toFloat()
        val angulo = (kotlin.math.atan2(y2 - y1, x2 - x1) * 180.0 / kotlin.math.PI).toFloat()

        val grosor = 3f

        val params = FrameLayout.LayoutParams(
            largo.coerceAtLeast(1f).toInt(),
            grosor.coerceAtLeast(1f).toInt()
        )
        linea.layoutParams = params
        linea.pivotX = 0f
        linea.pivotY = grosor / 2f
        linea.rotation = angulo
        linea.setX(x1)
        linea.setY(y1 - grosor / 2f)
    }

    private fun actualizarInfo() {
        if (bitmapOriginal == null) return

        val rect = rectanguloRecorteImagen()
        val ancho = rect.width()
        val alto = rect.height()
        val aspecto = if (alto > 0) String.format("%.2f:1", ancho.toFloat() / alto) else "1:1"
        val label = if (esHojaCalculo) getString(R.string.activity_crop_hoja_calculo_label) else ""
        txtInfo.text = "$label$ancho × $alto px ($aspecto)"
    }

    private fun mostrarTutorialSiEsNecesario() {
        if (!esHojaCalculo) return
        val prefs: android.content.SharedPreferences = getSharedPreferences("escanercsv_prefs", MODE_PRIVATE)
        if (prefs.getBoolean("tuto_crop_mostrado", false)) return

        val dialogo = MaterialAlertDialogBuilder(this@CropActivity)
        dialogo.setTitle(R.string.activity_crop_dialogo_titulo)
        dialogo.setMessage(R.string.activity_crop_dialogo_mensaje)
        dialogo.setPositiveButton(R.string.activity_crop_dialogo_positivo) { _, _ ->
            prefs.edit().putBoolean("tuto_crop_mostrado", true).apply()
        }
        dialogo.setCancelable(false)
        dialogo.show()
    }

    private fun aplicarRecorte() {
        if (bitmapOriginal == null) return

        try {
            val rect = rectanguloRecorteImagen()

            val anchoMin = 10
            val altoMin = 10

            val left = rect.left.coerceIn(0, bitmapOriginal!!.width - anchoMin)
            val top = rect.top.coerceIn(0, bitmapOriginal!!.height - altoMin)
            val right = rect.right.coerceIn(left + anchoMin, bitmapOriginal!!.width)
            val bottom = rect.bottom.coerceIn(top + altoMin, bitmapOriginal!!.height)

            // Rechazar recorte degenerado (ancho o alto menor al minimo)
            if (right - left < anchoMin || bottom - top < altoMin) {
                Toast.makeText(this, R.string.activity_crop_recorte_pequeno, Toast.LENGTH_SHORT).show()
                return
            }

            bitmapRecortado = Bitmap.createBitmap(
                bitmapOriginal!!,
                left,
                top,
                right - left,
                bottom - top
            )

            // Mostrar el botón de bitmapeado después del recorte exitoso
            btnActivarBitmapeado.visibility = android.view.View.VISIBLE

        } catch (e: Exception) {
            Toast.makeText(this, R.string.activity_crop_error_recortar, Toast.LENGTH_SHORT).show()
        }
    }

    /** Finaliza con el recorte aplicado y devuelve el resultado al fragmento. */
    private fun finalizarConRecorte() {
        bitmapRecortado ?: return

        val archivoTemporal = File(
            cacheDir,
            "recorte_${System.currentTimeMillis()}.jpg"
        )
        val salida = FileOutputStream(archivoTemporal)
        bitmapRecortado!!.compress(Bitmap.CompressFormat.JPEG, 90, salida)
        salida.flush()
        salida.close()

        val uriRecortado = Uri.fromFile(archivoTemporal)

        val intentResultado = Intent()
        intentResultado.putExtra("uriRecortado", uriRecortado)
        setResult(Activity.RESULT_OK, intentResultado)
        finish()
    }

    /** Guarda el recorte en un archivo temporal y lanza PreprocesamientoActivity con su URI. */
    private fun guardarRecorteYLanzarBitmapeado() {
        bitmapRecortado ?: return

        val archivoTemporal = File(
            cacheDir,
            "recorte_${System.currentTimeMillis()}.jpg"
        )
        val salida = FileOutputStream(archivoTemporal)
        bitmapRecortado!!.compress(Bitmap.CompressFormat.JPEG, 90, salida)
        salida.flush()
        salida.close()

        val uriRecortado = Uri.fromFile(archivoTemporal)

        val intent = Intent(this@CropActivity, PreprocesamientoActivity::class.java)
        intent.putExtra("uriRecortado", uriRecortado)
        startActivityForResult(intent, CODIGO_BITMAPEADO)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CODIGO_BITMAPEADO && resultCode == Activity.RESULT_OK && data != null) {
            val uriBitmapado = data.getParcelableExtra<Uri>("uriBitmapado")
            if (uriBitmapado != null) {
                val intentResultado = Intent()
                intentResultado.putExtra("uriRecortado", uriBitmapado)
                setResult(Activity.RESULT_OK, intentResultado)
                finish()
            }
        }
    }

    // --- Acciones rápidas de recorte (estilo CamScanner) ---

    private fun aplicarRecorteRapido(lado: String) {
        if (bitmapOriginal == null) return

        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()
        val margen = 40f * resources.displayMetrics.density

        when (lado) {
            "izquierda" -> {
                xSI = margen
                ySI = margen
                xSD = anchoView / 2f
                ySD = margen
                xII = margen
                yII = altoView - margen
                xID = anchoView / 2f
                yID = altoView - margen
            }
            "derecha" -> {
                xSI = anchoView / 2f
                ySI = margen
                xSD = anchoView - margen
                ySD = margen
                xII = anchoView / 2f
                yII = altoView - margen
                xID = anchoView - margen
                yID = altoView - margen
            }
        }

        actualizarTodo()
    }

    private fun aplicarRecorteAuto() {
        if (bitmapOriginal == null) return

        // Recorte centrado que ocupa el 70% del ancho y 60% del alto
        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()
        val anchoRecorte = anchoView * 0.7f
        val altoRecorte = altoView * 0.6f
        val xCentro = anchoView / 2f
        val yCentro = altoView / 2f

        xSI = xCentro - anchoRecorte / 2f
        ySI = yCentro - altoRecorte / 2f
        xSD = xCentro + anchoRecorte / 2f
        ySD = yCentro - altoRecorte / 2f
        xII = xCentro - anchoRecorte / 2f
        yII = yCentro + altoRecorte / 2f
        xID = xCentro + anchoRecorte / 2f
        yID = yCentro + altoRecorte / 2f

        actualizarTodo()
    }

    private fun aplicarRecorteTodo() {
        if (bitmapOriginal == null) return

        val anchoView = imgACortar.width.toFloat()
        val altoView = imgACortar.height.toFloat()
        val margen = 20f * resources.displayMetrics.density

        xSI = margen
        ySI = margen
        xSD = anchoView - margen
        ySD = margen
        xII = margen
        yII = altoView - margen
        xID = anchoView - margen
        yID = altoView - margen

        actualizarTodo()
    }

    private fun cargarBitmapDesdeUri(uri: Uri): Bitmap? {
        return try {
            val stream = contentResolver.openInputStream(uri) ?: return null

            val opciones = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(stream, null, opciones)
            stream.close()

            val maxDimensión = maxOf(opciones.outWidth, opciones.outHeight)
            var inSampleSize = 1
            while (maxDimensión / (inSampleSize * 2) > 2048) {
                inSampleSize *= 2
            }

            val stream2 = contentResolver.openInputStream(uri) ?: return null
            val opciones2 = BitmapFactory.Options().apply {
                inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeStream(stream2, null, opciones2).also { bmp ->
                stream2.close()
            }
        } catch (e: Exception) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bitmapOriginal?.recycle()
    }

    inner class ScaleListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor
            val cx = detector.focusX
            val cy = detector.focusY
            this@CropActivity.aplicarZoom(factor, cx, cy)
            return true
        }
    }

    inner class TapListener : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(evento: MotionEvent): Boolean {
            this@CropActivity.resetearZoom()
            return true
        }

        override fun onSingleTapUp(evento: MotionEvent): Boolean {
            return false
        }
    }
}
