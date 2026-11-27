# SEGURIDAD ANTIFRAUDE — Protección de créditos/tokens en EscanerCSV

**Proyecto:** EscanerCSV (app Android nativa, Kotlin, Views/Compose mixto, standalone, no publicada en Google Play)  
**Modelo de negocio:** créditos de escaneo en la nube comprados vía PayPal.me (https://paypal.me/RE0nline), activados manualmente por el dueño tras ver el comprobante. Modo offline (MLKit/Tesseract) gratis e ilimitado.  
**Autor:** análisis de seguridad móvil / reverse engineering  
**Fecha:** 2026-11-25

---

## 1. Contexto y modelo de amenaza

EscanerCSV es una app **standalone sin servidor propio de validación de compras**. El pago ocurre fuera de la app (PayPal.me) y el dueño activa los créditos manualmente. Eso significa que **todo el estado de créditos reside en el dispositivo del usuario**, y el usuario tiene control total sobre ese dispositivo.

### Amenazas relevantes

| Amenaza | Qué hace el atacante | Impacto en EscanerCSV |
|---------|----------------------|-----------------------|
| Edición de SharedPreferences | Abre `/data/data/com.MGP.escanercsv/shared_prefs/` (root) o usa `adb backup` / `adb shell run-as` y edita el XML | Créditos ilimitados |
| Cheat Engine / Game Guardian | Inyecta en el proceso de la app y modifica el valor de créditos en memoria RAM en tiempo real | Créditos ilimitados mientras la app está abierta |
| APK decompilado/reempaquetado | Descompila el APK (apktool), modifica la lógica (siempre devolver "créditos OK"), recompila, firma con su propia clave y reinstala | Bypass total de comprobaciones locales |
| Root / Magisk / KernelSU | Acceso total al sistema de archivos, memoria de otros procesos, desactivar protecciones del OS | Bypass de prácticamente cualquier defensa local |
| Backup / restore | `adb backup`, extrae `shared_prefs`, edita, restaura | Créditos modificados |
| Depuración remota | `Debug.isDebuggerConnected`, JDWP, attach de depurdor | Inspección y modificación de estado en tiempo real |

### Principio fundamental

> **Sin un servidor propio que valide los créditos, ninguna protección local es infalible.** Todo lo que se haga en el dispositivo puede ser inspeccionado, parcheado o sustituido por un usuario con root o conocimientos de reverse engineering. El objetivo de esta guía es **subir el coste y la complejidad** del ataque (disuasión por "security by obscurity" + defensa en capas), no impedirlo absolutamente.

---

## 2. Técnicas para proteger créditos/estado sin servidor propio

### 2.1 Ofuscación del código (R8 / ProGuard)

El primer obstáculo es que el atacante no pueda leer fácilmente la lógica de validación de créditos. Android usa **R8** en lugar de ProGuard desde el plugin de Gradle 3.4.0+.

**Habilitar en `app/build.gradle.kts`:**

```kotlin
android {
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}
```

**`proguard-rules.pro` sugerido:**

```proguard
# Mantener puntos de entrada de la app
-keep class com.MGP.escanercsv.MainActivity { *; }
-keep class com.MGP.escanercsv.CreditosStore { *; }
-keep class com.MGP.escanercsv.integrity.* { *; }

# Ofuscar nombres de clases y métodos del módulo de créditos
-obfuscate
-allowaccessmodification

# Mantener clases del sistema y libs
-keep class androidx.** { *; }
-keep class com.google.mlkit.** { *; }
-keepnames class com.MGP.escanercsv.ocr.* { *; }

# No eliminar código nativo/reflexión usada
-keepclasseswithmembers class * {
    native <methods>;
}
```

**Referencia:** R8 reduce, ofusca y optimiza el código en release. https://developer.android.com/topic/performance/app-optimization/enable-app-optimization

> **Limitación:** R8 dificulta la lectura del código, pero un atacante con APKTool + Jadx + tiempo puede reconstruir la lógica. No es una barrera de seguridad real, solo un disuasivo.

---

### 2.2 Cifrado del estado sensible (reemplazo de SharedPreferences en claro)

Actualmente la app usa `SharedPreferences` en claro (`escanercsv_prefs`, `MODE_PRIVATE`). Cualquier usuario con root (o `adb run-as` en debug) puede leer/escribir ese XML directamente.

**`EncryptedSharedPreferences` está deprecado** desde la versión 1.1.0 de `androidx.security:security-crypto`. La documentación oficial indica que debe reemplazarse por cifrado manual o Jetpack DataStore con cifrado. https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences

**Recomendación práctica para esta app:** usar **Android Keystore** para generar una clave simétrica AES-256 que nunca sale del TEE/StrongBox del dispositivo, y cifrar manualmente el JSON de créditos antes de guardarlo en un archivo privado de `internal storage` (no en SharedPreferences, o en SharedPreferences pero con valores cifrados).

**Ejemplo Kotlin — `CreditosStore` con cifrado + HMAC:**

```kotlin
package com.MGP.escanercsv.integrity

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.Key
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object CreditosStore {

    private const val PREFS_NAME = "escanercsv_credits"
    private const val KEY_CREDITS_JSON = "credits_json"
    private const val KEY_CREDITS_HMAC = "credits_hmac"
    private const val KEY_ALIAS = "escanercsv_credits_key"

    private val hmacKey: SecretKeySpec by lazy {
        SecretKeySpec("clave-hmac-ofuscada-en-codigo-nativo".toByteArray(Charsets.UTF_8), "HmacSHA256")
    }

    private val prefs: android.content.SharedPreferences by lazy {
        EncryptedSharedPreferences.create(
            context = appContext,
            fileName = PREFS_NAME,
            masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private var appContext: Context = ...
        // inicializar en Application.onCreate

    /** Estado de créditos. */
    data class CreditosState(
        val nube: Int,
        val version: Long = 1,
        val timestamp: Long = System.currentTimeMillis()
    )

    /** Guarda créditos cifrados + firma HMAC del estado. */
    fun guardar(state: CreditosState) {
        val json = Gson().toJson(state)
        val hmac = hmacSha256(json)
        prefs.edit()
            .putString(KEY_CREDITS_JSON, json)
            .putString(KEY_CREDITS_HMAC, hmac)
            .apply()
    }

    /** Lee y valida integridad. Devuelve null si fue manipulado. */
    fun leer(): CreditosState? {
        val json = prefs.getString(KEY_CREDITS_JSON, null) ?: return null
        val hmacGuardado = prefs.getString(KEY_CREDITS_HMAC, null) ?: return null
        if (!constantesIguales(hmacSha256(json), hmacGuardado)) return null
        return Gson().fromJson(json, CreditosState::class.java)
    }

    private fun hmacSha256(data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun constantesIguales(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var resultado = 0
        for (i in a.indices) resultado or= a[i].code toInt() xor b[i].code toInt()
        return resultado == 0
    }
}
```

**Nota sobre `EncryptedSharedPreferences`:** aunque ofusca claves y valores con claves del Android Keystore, **no protege contra un atacante con root** que puede hacer hook a las llamadas de cifrado o extraer la clave del Keystore si el dispositivo no tiene StrongBox. Además, el archivo de preferencias no debe incluirse en copias de seguridad automáticas (ver 2.3).

**Referencia OWASP MASTG:** `MASTG-KNOW-0036` advierte que guardar datos sensibles sin cifrar en SharedPreferences expone los datos al usuario y a otras apps con el mismo UID, y recomienda cifrado + Android Keystore. https://mas.owasp.org/MASTG/knowledge/android/MASVS-STORAGE/MASTG-KNOW-0036/

---

### 2.3 Almacenamiento redundante en varios sitios + exclusión de backup

No confíes en un único sitio. Guarda el estado de créditos en **al menos dos sitios independientes** (por ejemplo, SharedPreferences cifrado + archivo privado en `internal storage` + opcionalmente una tabla SQLite interna) y comprueba que coinciden al iniciar.

**Dónde guardar (recomendado):**

1. `context.getSharedPreferences("creditos", Context.MODE_PRIVATE)` — cifrado.
2. `context.getFileStreamPath("creditos.dat")` — archivo privado en `/data/data/com.MGP.escanercsv/files/`, cifrado.
3. No uses `getExternalFilesDir()`, SD card, o `MODE_WORLD_READABLE`/`MODE_WORLD_WRITEABLE` (obsoletos e inseguros).

**Excluir de backup (`AndroidManifest.xml`):**

```xml
<application
    android:allowBackup="false"
    android:dataExtractionRules="@xml/data_extraction_rules"
    android:fullBackupContent="@xml/backup_rules"
    ... >
```

En `res/xml/data_extraction_rules.xml` asegurar que no se extraen los archivos de créditos:

```xml
<?xml version="1.0" encoding="utf-8"?>
<data-extraction-rules>
    <cloud-backup>
        <exclude domain="sharedpref" path="creditos.xml" />
        <exclude domain="file" path="creditos.dat" />
        <exclude domain="database" path="creditos.db" />
    </cloud-backup>
    <device-transfer>
        <exclude domain="sharedpref" path="creditos.xml" />
        <exclude domain="file" path="creditos.dat" />
        <exclude domain="database" path="creditos.db" />
    </device-transfer>
</data-extraction-rules>
```

La app ya tiene `dataExtractionRules` y `backup_rules` definidos, pero `allowBackup="true"` en el actual `AndroidManifest.xml`. **Cambiarlo a `false`** para release.

---

### 2.4 Checksums y firmas con clave embebida ofuscada

El estado de créditos debe ir **firmado** para que no sea editable sin detección. Como no hay servidor, la clave privada de firma debe embebirse en la app.

**Prácticas para proteger la clave embebida:**

- Nunca escribir la clave en texto plano en un string de recursos (`strings.xml`) ni en código Kotlin legible.
- Dividir la clave en fragmentos y reconstruirla en tiempo de ejecución (split obfuscation).
- Guardar una parte en código nativo (C++ vía JNI/NDK) y otra en Kotlin, de modo que un atacante que lea solo el smali no tenga la clave completa.
- Opcionalmente, derivar la clave del `ANDROID_ID` + `Build.SERIAL` + un salt embebido, para que la firma esté ligada al dispositivo.

**Ejemplo de firma HMAC integrada en `guardar()`/`leer()` (arriba en 2.2).** Si la HMAC no coincide al leer → considerar el estado como manipulado y resetear a modo offline (0 créditos nube).

> **Limitación:** un atacante con root puede hacer hook al método de verificación de HMAC (frida/xposed) para que siempre devuelva `true`, o extraer la clave de la memoria. Es disuasión, no blindaje.

---

### 2.5 Validación al iniciar y antes de descontar un crédito (modo cloud)

La lógica de descuento de crédito en modo cloud debe ser una **sección crítica** que valide todo antes de restar:

```kotlin
fun descontarCreditoNube(): Boolean {
    val estado = CreditosStore.leer() ?: return false
    if (detectarRoot() || detectarDepurador() || detectarGameGuardian()) {
        return false
    }
    if (estado.nube <= 0) return false
    val nuevo = estado.copy(nube = estado.nube - 1, version = estado.version + 1)
    CreditosStore.guardar(nuevo)
    return true
}
```

**Reglas de oro:**

1. **Validar siempre antes de descontar**, nunca después.
2. Si la firma/checksum falla → resetear créditos nube a 0 y permitir solo modo offline.
3. Nunca confíes en el valor devuelto por `SharedPreferences` directamente sin verificar su firma.

---

## 3. Detección de manipulación (root, reempaquetado, Cheat Engine / Game Guardian)

### 3.1 Detección de root

Un dispositivo con root puede leer la memoria de la app, modificar archivos de datos y desactivar protecciones. Técnicas comunes:

| Técnica | Qué comprueba | Clase/Método Android |
|---------|---------------|----------------------|
| Binarios root | Existencia de `/system/bin/su`, `/system/xbin/su`, `/system/xbin/daemonsu`, `/sbin/su`, etc. | `java.io.File.exists()` |
| Apps root instaladas | Paquetes como `com.topjohnwu.magisk`, `com.koushikdutta.superuser`, etc. | `PackageManager.getPackageInfo()` / `queryIntentActivities()` |
| Build tags de depuración | `ro.build.type=userdebug` o `eng`, `ro.debuggable=1` | `android.os.Build.TYPE`, `Build.DEBUG` |
| Propiedades de root persistentes | `init.svc.magiskd`, `sys.magisk.version` | `System.getProperty()` |
| Montajes modificados | `/system` montado read-write | Lectura de `/proc/mounts` |

**Ejemplo Kotlin — `RootDetector`:**

```kotlin
package com.MGP.escanercsv.integrity

object RootDetector {

    private val suPaths = listOf(
        "/system/bin/su", "/system/xbin/su", "/system/bin/failsafe/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
        "/system/bin/failsafe/su", "/sbin/su"
    )

    private val rootPackages = listOf(
        "com.topjohnwu.magisk", "com.koushikdutta.superuser",
        "com.thirdparty.superuser", "eu.chainfire.supersu"
    )

    fun esRoot(): Boolean {
        return rutasSuExisten() || paquetesRootInstalados() || buildEsDepuracion()
    }

    private fun rutasSuExisten(): Boolean = suPaths.any { java.io.File(it).exists() }

    private fun paquetesRootInstalados(context: android.content.Context): Boolean {
        return rootPackages.any { pkg ->
            try {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    private fun buildEsDepuracion(): Boolean {
        return Build.TYPE.contains("userdebug", ignoreCase = true) ||
               Build.TYPE.contains("eng", ignoreCase = true) ||
               Build.DEBUG
    }
}
```

**Referencias:**
- https://hacktricks.wiki/en/mobile-pentesting/android-app-pentesting/play-integrity-attestation-bypass.html
- https://docs.talsec.app/appsec-articles/glossary/root-detection/challenges-in-root-detection-magisk-hide-zygisk-shamiko-play-integrity-fix

> **Limitación:** Magisk con Zygisk + Shamiko puede ocultar root de forma muy efectiva. La detección de root nunca es definitiva.

### 3.2 Detección de app decompilada/reempaquetado y depuración

**Firma del APK:** comprobar que la app está firmada con tu certificado original. Si un atacante recompila el APK, la firma cambia.

```kotlin
fun verifyAppSignature(context: Context): Boolean {
    val pkgName = context.packageName
    val info = try {
        context.packageManager.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (e: Exception) {
        return false
    }
    val signatures = info.signingCertificateChain
    val expectedHash = "..." // SHA-256 de tu certificado de release
    return signatures.any { it.toByteArray().toHexString() == expectedHash }
}
```

**Depuración:** si la app es depurable o hay un depurador conectado, bloquear modo cloud.

```kotlin
fun isDebuggable(context: Context): Boolean {
    return (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
}

fun debuggerConectado(): Boolean = android.os.Debug.isDebuggerConnected
```

**Play Integrity API:** Google ofrece una API que verifica que el binario no fue modificado, que está instalado desde Google Play y que el dispositivo es genuino. **Sin embargo**, EscanerCSV no está publicada en Google Play y es standalone, por lo que **Play Integrity no es directamente aplicable** sin publicar en Play y tener un servidor backend que valide el token. Incluso así, se puede bypass en root.

**Referencia:** https://developer.android.com/google/play/integrity

### 3.3 Detección de Cheat Engine / Game Guardian (editores de memoria)

Game Guardian y herramientas similares operan como procesos separados que inyectan código o modifican la memoria de la app objetivo. Técnicas de detección (sin servidor):

| Técnica | Implementación |
|---------|----------------|
| Procesos sospechosos | Leer `/proc` y buscar nombres como `gameguardian`, `gg`, `cheatengine`, etc. |
| Paquetes instalados | Buscar `com.android.gameguardian`, `com.android.cheatengine`, etc. |
| Librerías nativas cargadas | Inspeccionar `/proc/<pid>/maps` por `libgadget.so`, `libgameguardian.so`, `libxposed.so`, `libfrida.so`, `libsubstrate.so` |
| Puertos de depuración | Detectar `jdwp` activo o puertos abiertos usados por herramientas de cheating |

**Ejemplo Kotlin — `MemoryEditorDetector`:**

```kotlin
package com.MGP.escanercsv.integrity

object MemoryEditorDetector {

    private val sospechosos = listOf(
        "gameguardian", "gg", "cheatengine", "cheat engine",
        "sword", "lucky", "xmodgame", "sbgamehacker"
    )

    private val libsSospechosas = listOf(
        "libgadget.so", "libgameguardian.so", "libxposed.so",
        "libfrida.so", "libsubstrate.so", "libcydia.so"
    )

    fun detectar(): Boolean {
        return procesosSospechosos() || libsNativasSospechosas()
    }

    private fun procesosSospechosos(): Boolean {
        val procDir = java.io.File("/proc")
        procDir.listFiles()?.forEach { carpeta ->
            val nombre = carpeta.name
            if (nombre.all { it.isDigit() }) {
                val cmdline = java.io.File("/proc/$nombre/cmdline").readText().lowercase()
                if (sospechosos.any { cmdline.contains(it) }) return true
            }
        }
        return false
    }

    private fun libsNativasSospechosas(): Boolean {
        val maps = java.io.File("/proc/self/maps").readLines()
        return maps.any { linea ->
            libsSospechosas.any { linea.contains(it) }
        }
    }
}
```

**Referencias:**
- https://stackoverflow.com/questions/30842310/android-games-strategies-to-defeat-memory-editors-for-cheating
- https://www.appdome.com/how-to/mobile-cheat-prevention/mobile-app-modding-detection/block-gameguardian-cheating-apps-in-android-games/
- https://github.com/Kahllo/Anti_GameGuardian

> **Limitación:** un atacante con root puede renombrar procesos, usar Frida/Xposed para ocultar librerías, o hacer hook a `read()`/`open()` de `/proc` para devolver datos falsos. La detección de memoria en tiempo real sin servidor es muy limitada.

---

## 4. Estrategia para la activación manual de créditos (pago PayPal)

Como el pago es externo (PayPal.me) y la activación es manual, el dueño debe entregar al usuario algún **token o código de activación** que la app valide localmente.

### Flujo recomendado

1. El usuario envía comprobante de PayPal al dueño.
2. El dueño genera un código de activación (por ejemplo, JWT simple o string firmado) que contenga: `usuarioId`, `cantidadCreditos`, `fechaExpiración`, `firma`.
3. La firma se genera con una **clave privada** que solo el dueño conoce.
4. La app trae embebida (ofuscada) la **clave pública** para verificar la firma.
5. Al introducir el código, la app verifica la firma. Si es válida, guarda los créditos cifrados y firmados (HMAC) internamente.
6. Antes de cada descuento en modo cloud, valida integridad.

**Ejemplo de verificación de firma (esquema, no implementación criptográfica completa):**

```kotlin
object ActivadorCreditos {

    private val clavePublicaOfuscada: ByteArray by lazy {
        fragmentoA + fragmentoB + fragmentoC
    }

    fun activar(codigo: String, firma: String): Boolean {
        if (!verificarFirma(codigo, firma, clavePublicaOfuscada)) return false
        val datos = parsearCodigo(codigo) ?: return false
        if (datos.expiracion < System.currentTimeMillis()) return false
        CreditosStore.guardar(CreditosState(nube = datos.cantidadCreditos))
        return true
    }
}
```

**Recomendaciones adicionales:**

- Usar **códigos de un solo uso** (marcados como "usados" si hubiera servidor; sin servidor, al menos limitar por dispositivo mediante `Settings.Secure.ANDROID_ID` incluido en el código firmado).
- Incluir el `ANDROID_ID` o `Build.SERIAL` en el código de activación para que un código no funcione en otro dispositivo.
- Mostrar el estado de créditos solo si la firma interna es válida; si falla, resetear a modo offline.

---

## 5. Limitaciones realistas (lo que se puede y no se puede evitar)

Esta es la parte más importante: **sé honesto sobre lo que no se puede evitar.**

### Lo que SÍ se puede evitar/dificultar

- Usuario común sin root que abre el archivo XML de SharedPreferences con un explorador de archivos: **bloqueado** (cifrado + internal storage + `MODE_PRIVATE`).
- Edición simple de valores en SharedPreferences desde una app de edición de preferencias (sin root): **bloqueado**.
- Reempaquetado casual del APK sin re-firmar correctamente: **detectable** (verificación de firma).
- Usuario que intenta editar créditos con Cheat Engine en un dispositivo **no root** (la app protege su propia memoria de otros procesos de usuario por sandbox de Android): **dificultado**.

### Lo que NO se puede evitar (usuario con root / RE experimentado)

- **Extracción de claves embebidas:** con Frida, Xposed, o descompilación, un atacante experimentado puede extraer cualquier clave embebida en el APK.
- **Hook a funciones de verificación:** con Frida/Xposed se puede hacer que `leer()` siempre devuelva el valor deseado, o que la verificación de HMAC siempre retorne `true`.
- **Modificación de memoria en tiempo real:** con Game Guardian/Cheat Engine en root, el atacante puede buscar el valor de créditos en RAM y cambiarlo directamente, bypassando toda validación de archivo/preferencias.
- **Reempaquetado completo con parcheo del código de seguridad:** el atacante puede eliminar las llamadas a `detectarRoot()`, `verificarAppSignature()`, y la verificación de HMAC, recompilando un APK "limpio".
- **Rollback / clonar datos:** con root se puede hacer copia de seguridad del estado de créditos, gastar créditos, y restaurar el backup.

### Conclusión honesta

> **Sin un servidor propio que valide los créditos y emita tokens de activación, la seguridad es puramente disuasoria ("security by obscurity").** Un usuario con root y herramientas de reverse engineering podrá obtener créditos ilimitados si se lo propone. El objetivo de esta guía es subir lo suficiente la barrera para disuadir al atacante ocasional y proteger frente a manipulaciones casuales, no crear un sistema inviolable.

**La única protección real contra fraude de créditos es un servidor de validación propio.** Si el negocio crece, se recomienda migrar a un modelo donde el backend emita y valide tokens de créditos, y la app consulte al servidor antes de descontar en modo cloud.

---

## 6. Recomendaciones prácticas concretas para esta app (Kotlin)

### Checklist de implementación

| # | Acción | Archivo/código | Prioridad |
|---|--------|----------------|-----------|
| 1 | Cambiar `android:allowBackup="false"` en release | `AndroidManifest.xml` | Alta |
| 2 | Revisar `data_extraction_rules.xml` y `backup_rules.xml` para excluir archivos de créditos | `res/xml/` | Alta |
| 3 | Habilitar `isMinifyEnabled = true` y `isShrinkResources = true` en release | `app/build.gradle.kts` | Alta |
| 4 | Agregar reglas de ProGuard para ofuscar módulo de créditos | `proguard-rules.pro` | Alta |
| 5 | Crear `CreditosStore` con cifrado (EncryptedSharedPreferences o AES manual + Keystore) + HMAC | nuevo paquete `com.MGP.escanercsv.integrity` | Alta |
| 6 | Guardar créditos en al menos 2 sitios (SharedPreferences cifrado + archivo privado) | `CreditosStore` | Media |
| 7 | Validar firma/HMAC al iniciar y antes de cada descuento en modo cloud | `EscanerCSVViewModel` o repositorio de créditos | Alta |
| 8 | Agregar `RootDetector` y bloquear modo cloud si root detectado | `com.MGP.escanercsv.integrity.RootDetector` | Media |
| 9 | Agregar `MemoryEditorDetector` (procesos + libs nativas sospechosas) | `com.MGP.escanercsv.integrity.MemoryEditorDetector` | Media |
| 10 | Agregar verificación de firma del APK | `com.MGP.escanercsv.integrity.AppIntegrity` | Media |
| 11 | Detectar depurador (`Debug.isDebuggerConnected`, `FLAG_DEBUGGABLE`) y bloquear | `MainActivity.onCreate` / `Application.onCreate` | Media |
| 12 | Diseñar flujo de activación manual con código firmado por el dueño | `ActivadorCreditos` | Alta |

### Dependencias sugeridas (agregar a `app/build.gradle.kts` si se usa cifrado manual)

```kotlin
dependencies {
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.0")
}
```

### Dónde guardar el estado de créditos (resumen)

| Sitio | Ruta ejemplo | Ventaja | Desventaja |
|-------|--------------|---------|------------|
| SharedPreferences cifrado | `/data/data/com.MGP.escanercsv/shared_prefs/creditos.xml` | Fácil API, cifrado automático | Un solo archivo, detectable |
| Archivo privado (internal storage) | `/data/data/com.MGP.escanercsv/files/creditos.dat` | Control total del formato | Más código manual |
| SQLite interno | `/data/data/com.MGP.escanercsv/databases/creditos.db` | Estructurado, múltiples tablas | Overhead para pocos datos |

**Recomendación:** usar SharedPreferences cifrado como sitio principal + archivo privado cifrado como respaldo redundante. Ambos excluidos de backup.

---

## 7. Fuentes y referencias web

1. **Android Developers — EncryptedSharedPreferences (deprecated en 1.1.0).** https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences
2. **Android Developers — Play Integrity API.** https://developer.android.com/google/play/integrity
3. **OWASP MASTG — MASTG-KNOW-0036: Shared Preferences.** https://mas.owasp.org/MASTG/knowledge/android/MASVS-STORAGE/MASTG-KNOW-0036/
4. **Android Developers — Enable app optimization with R8.** https://developer.android.com/topic/performance/app-optimization/enable-app-optimization
5. **StackOverflow — Strategies to defeat memory editors for cheating.** https://stackoverflow.com/questions/30842310/android-games-strategies-to-defeat-memory-editors-for-cheating
6. **Appdome — Block GameGuardian & Cheating Apps.** https://www.appdome.com/how-to/mobile-cheat-prevention/mobile-app-modding-detection/block-gameguardian-cheating-apps-in-android-games/
7. **GitHub — Kahllo/Anti_GameGuardian.** https://github.com/Kahllo/Anti_GameGuardian
8. **HackTricks — Play Integrity Attestation Bypass / Root detection.** https://hacktricks.wiki/en/mobile-pentesting/android-app-pentesting/play-integrity-attestation-bypass.html
9. **Talsec — Challenges in Root Detection (Magisk, Zygisk, Shamiko, Play Integrity Fix).** https://docs.talsec.app/appsec-articles/glossary/root-detection/challenges-in-root-detection-magisk-hide-zygisk-shamiko-play-integrity-fix

---

> **Nota final:** este documento es una guía de buenas prácticas de seguridad defensiva para una app standalone sin servidor de validación propia. No garantiza invulnerabilidad frente a atacantes con root o conocimientos avanzados de reverse engineering. Para una protección sólida de créditos de pago, se recomienda implementar un servidor de validación propio.