package com.MGP.escanercsv

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.util.Locale

/**
 * Utilidad para cambiar el idioma de la aplicación en tiempo de ejecución.
 *
 * Guarda la preferencia en SharedPreferences y la aplica sobre el Context de la
 * actividad para que los recursos de strings se carguen en el idioma elegido.
 */
object LocaleHelper {

    const val PREFS_NAME = "escanercsv_prefs"
    const val PREF_APP_LANGUAGE = "app_language"
    const val LANG_SPANISH = "es"
    const val LANG_ENGLISH = "en"

    /**
     * Devuelve el idioma guardado (por defecto español).
     */
    fun getSavedLanguage(context: Context): String {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(PREF_APP_LANGUAGE, LANG_SPANISH) ?: LANG_SPANISH
    }

    /**
     * Guarda el idioma elegido en SharedPreferences.
     */
    fun saveLanguage(context: Context, language: String) {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(PREF_APP_LANGUAGE, language).apply()
    }

    /**
     * Devuelve un Context envuelto con el locale indicado, para usarlo en attachBaseContext.
     */
    fun applyLocale(context: Context, language: String): Context {
        val locale = Locale(language)
        Locale.setDefault(locale)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val configuration = context.resources.configuration
            configuration.setLocale(locale)
            val localeList = android.os.LocaleList(locale)
            android.os.LocaleList.setDefault(localeList)
            configuration.setLocales(localeList)
            context.createConfigurationContext(configuration)
        } else {
            val configuration = context.resources.configuration
            configuration.locale = locale
            context.createConfigurationContext(configuration)
        }
    }
}
