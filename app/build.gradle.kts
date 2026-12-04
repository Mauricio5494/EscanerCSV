plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.MGP.escanercsv"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.MGP.escanercsv"
        minSdk = 29
        targetSdk = 37
        versionCode = 5
        versionName = "v0.0.3b-3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    packagingOptions {
        exclude("META-INF/*.SF")
        exclude("META-INF/*.DSA")
        exclude("META-INF/*.RSA")
        exclude("META-INF/DEPENDENCIES")
        exclude("META-INF/DEPENDENCIES.txt")
        exclude("META-INF/dependencies.txt")
        exclude("META-INF/LICENSE.txt")
        exclude("META-INF/NOTICE.txt")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.mlkit:text-recognition:${libs.versions.mlkitTextRecognition.get()}")
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // To recognize Latin script
    implementation("com.google.mlkit:text-recognition:16.0.1")
// To recognize Chinese script
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
// To recognize Devanagari script
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")
// To recognize Japanese script
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
// To recognize Korean script
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")

    // Apache POI para generar XLSX compatible con Excel de escritorio
    implementation(libs.poi)
    implementation(libs.poiOoxml)

    // Apache PDFBox para Android (puerto sin dependencias de java.awt, compatible con Android).
    // Fuentes vendored directamente en app/src/main/java/com/tom_roush/pdfbox (versión 2.0.27.0)
    // porque el repositorio oficial de Tom Roush está caído y la versión precacheada en JitPack
    // (v2.0.7.0) tiene un bug en el <clinit> de PDFTextStripper (recurso BidiMirroring.txt ausente
    // -> NPE). Se inicializa PDFBoxResourceLoader con el Context en PdfTableExtractor.init.
    implementation("org.bouncycastle:bcprov-jdk15to18:1.73")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.73")
    implementation("org.bouncycastle:bcutil-jdk15to18:1.73")

    // Tesseract OCR (tess-two) como segunda opción offline de OCR
    implementation(libs.tessTwo)
}