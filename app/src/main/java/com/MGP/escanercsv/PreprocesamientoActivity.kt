package com.MGP.escanercsv

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.MGP.escanercsv.ocr.ImagePreprocessor
import java.io.File
import java.io.FileOutputStream

/**
 * Pantalla de preprocesamiento de imagen (bitmapeado) para OCR.
 *
 * Permite al usuario calibrar los filtros de:
 * - Escala de grises (checkbox)
 * - Contraste (SeekBar 0.0x - 3.0x)
 * - Binarización / umbral (SeekBar 0-255)
 * - Escalado (SeekBar 1x - 4x) para imágenes pequeñas
 * - Sharpening / realce de bordes (checkbox)
 *
 * Muestra una pre-visualización en tiempo real mientras se ajustan los sliders.
 *
 * Uso:
 *   startActivityForResult(intent, CODIGO_BITMAPEADO)
 *   // Resultado: intent.getParcelableExtra<Uri>("uriBitmapado")
 */
class PreprocesamientoActivity : AppCompatActivity() {

    private lateinit var imgVistaPrevia: ImageView
    private lateinit var seekUmbral: SeekBar
    private lateinit var seekContraste: SeekBar
    private lateinit var seekEscala: SeekBar
    private lateinit var chkGrises: CheckBox
    private lateinit var chkSharpening: CheckBox
    private lateinit var txtValorUmbral: TextView
    private lateinit var txtValorContraste: TextView
    private lateinit var txtValorEscala: TextView

    private var uriOriginal: Uri? = null
    private var bitmapOriginal: Bitmap? = null
    private var bitmapVistaPrevia: Bitmap? = null

    // Valores actuales
    private var umbralActual = 95
    private var contrasteActual = 1.0f
    private var escalaActual = 1.0f
    private var grisesActual = true
    private var sharpeningActual = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preprocesamiento)

        imgVistaPrevia = findViewById(R.id.imgVistaPrevia)
        seekUmbral = findViewById(R.id.seekUmbral)
        seekContraste = findViewById(R.id.seekContraste)
        seekEscala = findViewById(R.id.seekEscala)
        chkGrises = findViewById(R.id.chkGrises)
        chkSharpening = findViewById(R.id.chkSharpening)
        txtValorUmbral = findViewById(R.id.txtValorUmbral)
        txtValorContraste = findViewById(R.id.txtValorContraste)
        txtValorEscala = findViewById(R.id.txtValorEscala)

        uriOriginal = intent.getParcelableExtra("uriRecortado")
        if (uriOriginal == null) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }

        // Cargar bitmap desde URI
        bitmapOriginal = cargarBitmapDesdeUri(uriOriginal!!)
        if (bitmapOriginal == null) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }

        // Configurar sliders
        seekUmbral.max = 255
        seekUmbral.progress = umbralActual
        txtValorUmbral.text = "$umbralActual"

        // Contraste: 0.0f a 3.0f, mapeado a 0-100 en el SeekBar
        seekContraste.max = 100
        val contrasteInicial = ((contrasteActual - 0.0f) / 3.0f * 100).toInt()
        seekContraste.progress = contrasteInicial
        txtValorContraste.text = "1.0x"

        // Escala: 1x a 4x (mapeado a 0-300, donde 0=1x, 100=2x, 200=3x, 300=4x)
        seekEscala.max = 300
        val escalaInicial = ((escalaActual - 1.0f) / 3.0f * 300).toInt()
        seekEscala.progress = escalaInicial
        txtValorEscala.text = "1x"

        chkGrises.isChecked = grisesActual
        chkSharpening.isChecked = sharpeningActual

        // Pre-visualización inicial
        actualizarVistaPrevia()

        // Listeners en tiempo real
        seekUmbral.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                umbralActual = progress
                txtValorUmbral.text = "$progress"
                actualizarVistaPrevia()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) { }
            override fun onStopTrackingTouch(seekBar: SeekBar) { }
        })

        seekContraste.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                contrasteActual = (progress / 100f) * 3.0f
                txtValorContraste.text = "${"%.1f".format(contrasteActual)}x"
                actualizarVistaPrevia()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) { }
            override fun onStopTrackingTouch(seekBar: SeekBar) { }
        })

        seekEscala.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                escalaActual = 1.0f + (progress / 100f) * 3.0f
                txtValorEscala.text = "${"%.0f".format(escalaActual)}x"
                actualizarVistaPrevia()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) { }
            override fun onStopTrackingTouch(seekBar: SeekBar) { }
        })

        chkGrises.setOnCheckedChangeListener { _, isChecked ->
            grisesActual = isChecked
            actualizarVistaPrevia()
        }

        chkSharpening.setOnCheckedChangeListener { _, isChecked ->
            sharpeningActual = isChecked
            actualizarVistaPrevia()
        }

        // Botón aplicar
        findViewById<View>(R.id.btnAplicarBitmapeado).setOnClickListener {
            aplicarYContinuar()
        }

        // Botón cancelar
        findViewById<View>(R.id.btnCancelarBitmapeado).setOnClickListener {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }
    }

    /** Carga un Bitmap desde un URI de archivo. */
    private fun cargarBitmapDesdeUri(uri: Uri): Bitmap? {
        return try {
            BitmapFactory.decodeStream(contentResolver.openInputStream(uri))
        } catch (e: Exception) {
            null
        }
    }

    /** Renderiza una vista previa en tiempo real (bitmap reducido para velocidad). */
    private fun actualizarVistaPrevia() {
        val bitmapParaVistaPrevia = reducirParaVistaPrevia(bitmapOriginal!!)
        val procesado = ImagePreprocessor.procesar(
            bitmapParaVistaPrevia,
            aplicarGrises = grisesActual,
            aplicarBinarizacion = true,
            aplicarContraste = true,
            umbral = umbralActual,
            factorContraste = contrasteActual,
            factorEscala = escalaActual,
            aplicarSharpening = sharpeningActual
        )
        imgVistaPrevia.setImageBitmap(procesado)
        bitmapParaVistaPrevia.recycle()
    }

    /** Reduce el bitmap para la vista previa (máximo 500px de lado). */
    private fun reducirParaVistaPrevia(bitmap: Bitmap): Bitmap {
        val ladoMax = maxOf(bitmap.width, bitmap.height).toFloat()
        if (ladoMax <= 500f) return bitmap
        val escala = 500f / ladoMax
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * escala).toInt(),
            (bitmap.height * escala).toInt(),
            true
        )
    }

    /** Aplica los filtros al bitmap completo y devuelve el resultado al fragmento. */
    private fun aplicarYContinuar() {
        bitmapOriginal?.let { original ->
            val procesado = ImagePreprocessor.procesar(
                original,
                aplicarGrises = grisesActual,
                aplicarBinarizacion = true,
                aplicarContraste = true,
                umbral = umbralActual,
                factorContraste = contrasteActual,
                factorEscala = escalaActual,
                aplicarSharpening = sharpeningActual
            )

            val archivoTemporal = File(
                cacheDir,
                "bitmapado_${System.currentTimeMillis()}.jpg"
            )
            val salida = FileOutputStream(archivoTemporal)
            procesado.compress(Bitmap.CompressFormat.JPEG, 90, salida)
            salida.flush()
            salida.close()

            val uriBitmapado = Uri.fromFile(archivoTemporal)

            val intent = Intent()
            intent.putExtra("uriBitmapado", uriBitmapado)
            setResult(Activity.RESULT_OK, intent)
            finish()
        } ?: run {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bitmapOriginal?.recycle()
        bitmapVistaPrevia?.recycle()
    }
}
