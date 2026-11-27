package com.MGP.escanercsv

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    private lateinit var bottomNavigation: BottomNavigationView
    lateinit var viewModel: EscanerCSVViewModel

    override fun attachBaseContext(newBase: Context) {
        val lang = LocaleHelper.getSavedLanguage(newBase)
        super.attachBaseContext(LocaleHelper.applyLocale(newBase, lang))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        viewModel = ViewModelProvider(this).get(EscanerCSVViewModel::class.java)

        bottomNavigation = findViewById(R.id.bottomNavigation)

        // Mostrar el changelog la primera vez que se abre esta versión
        ChangelogManager.mostrarSiEsNuevo(this) {
            if (savedInstanceState == null) {
                cargarFragmento(HomeFragment())
            }
        }

        bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> {
                    cargarFragmento(HomeFragment())
                    true
                }
                R.id.nav_history -> {
                    cargarFragmento(HistoryFragment())
                    true
                }
                R.id.nav_options -> {
                    cargarFragmento(OptionsFragment())
                    true
                }
                else -> false
            }
        }
    }

    internal fun cargarFragmento(fragment: androidx.fragment.app.Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
    }

    fun navegarAHistorial() {
        cargarFragmento(HistoryFragment())
        bottomNavigation.selectedItemId = R.id.nav_history
    }

    override fun onDestroy() {
        super.onDestroy()
        com.MGP.escanercsv.ocr.OcrManager.get(applicationContext).liberar()
    }
}
