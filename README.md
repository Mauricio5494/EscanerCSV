# EscanerCSV

Aplicación Android para escanear documentos con OCR y exportar los resultados a CSV, HTML y XLSX.

[Español](#escanercsv-es) [English](#escanercsv-en)

![Android](https://img.shields.io/badge/Android-29%2B-green?style=for-the-badge)
![Versión](https://img.shields.io/badge/v0.0.4b-Experimental-blue?style=for-the-badge)

---

<a id="escanercsv-es"></a>
## EscanerCSV

Aplicación Android para escanear documentos usando OCR (Google ML Kit y Tesseract) y exportar la información extraída a archivos CSV, HTML y XLSX. Incluye pantalla de recorte de imagen, historial de escaneos persistente, pantalla de opciones y modo sin conexión.

### Características

- Captura de cámara y selección de galería
- OCR con Google ML Kit (texto simple)
- OCR offline con Tesseract
- Pantalla de recorte con zoom, pan y regla de tercios
- Exportación a CSV, HTML y XLSX
- Historial de escaneos con registro persistente
- Pantalla de opciones: motor de OCR, idioma para MLKit y idioma de la app (español / inglés)
- Botón de donación PayPal
- Modo sin conexión activado por defecto

### Capturas de pantalla

| Pantalla principal | Galería | Texto detectado |
|---|---|---|
| ![Pantalla principal](screenshots/01-pantalla-principal.jpg) | ![Galería](screenshots/02-galeria.jpg) | ![Texto detectado](screenshots/03-texto-detectado.jpg) |

| Resultado en Excel | Diálogo de exportar | Historial de escaneos |
|---|---|---|
| ![Resultado en Excel](screenshots/04-export-excel.jpg) | ![Diálogo de exportar](screenshots/05-dialogo-exportar.jpg) | ![Historial](screenshots/06-historial.jpg) |

| Pantalla de recorte | Opciones de OCR |
|---|---|
| ![Pantalla de recorte](screenshots/07-excel-resultado.jpg) | ![Opciones](screenshots/08-opciones.jpg) |

### Stack tecnológico

- Android (minSdk 29, targetSdk 37)
- Kotlin
- Google ML Kit Text Recognition
- Tesseract (tess-two)
- Apache POI para XLSX
- Material Components

### Cómo hacer funcionar esta app con tu build

Para compilar y ejecutar la app en tu propio dispositivo:

1. Clona el repositorio en tu computadora.
2. Abre el proyecto en Android Studio.
3. Crea un archivo `local.properties` en la carpeta raíz con la ruta de tu SDK de Android:
   ```
   sdk.dir=C:/Users/TuUsuario/AppData/Local/Android/Sdk
   ```
   En Linux o macOS usa la ruta correspondiente de tu sistema.
4. Sincroniza el proyecto con Gradle (botón Sync Project with Gradle Files en Android Studio).
5. Conecta un dispositivo Android con depuración USB activada o inicia un emulador.
6. Ejecuta la app desde Android Studio (Run > Run 'app').
7. Para generar un APK firmado, ve a Build > Generate Signed Bundle / APK y selecciona tu keystore. Si no tienes uno, créalo en ese mismo diálogo.

### Instalación

Descarga el APK de la última versión (v0.0.4b-Experimental) desde las releases del repositorio e instálalo en un dispositivo Android con depuración USB activada, o transfiere el archivo e instálalo manualmente.

### Versión actual

v0.0.4b-Experimental

---

<a id="escanercsv-en"></a>
## EscanerCSV

EscanerCSV is an Android application to scan documents using OCR (Google ML Kit and Tesseract) and export the extracted information to CSV, HTML, and XLSX files. It includes an image crop screen, persistent scan history, options screen, and offline mode.

### Features

- Camera capture and gallery selection
- OCR with Google ML Kit (simple text)
- Offline OCR with Tesseract
- Crop screen with zoom, pan, and rule of thirds
- Export to CSV, HTML, and XLSX
- Scan history with persistent records
- Options screen: OCR engine, MLKit language, and app language (Spanish / English)
- PayPal donation button
- Offline mode enabled by default

### Screenshots

<table>
  <tr>
    <td><img src="screenshots/01-pantalla-principal.jpg" alt="Main screen" width="200"/></td>
    <td><img src="screenshots/02-galeria.jpg" alt="Gallery" width="200"/></td>
    <td><img src="screenshots/03-texto-detectado.jpg" alt="Text detected" width="200"/></td>
    <td><img src="screenshots/04-export-excel.jpg" alt="Excel result" width="200"/></td>
  </tr>
  <tr>
    <td><img src="screenshots/05-dialogo-exportar.jpg" alt="Export dialog" width="200"/></td>
    <td><img src="screenshots/06-historial.jpg" alt="History" width="200"/></td>
    <td><img src="screenshots/07-excel-resultado.jpg" alt="Crop screen" width="200"/></td>
    <td><img src="screenshots/08-opciones.jpg" alt="Options" width="200"/></td>
  </tr>
</table>

### Tech stack

- Android (minSdk 29, targetSdk 37)
- Kotlin
- Google ML Kit Text Recognition
- Tesseract (tess-two)
- Apache POI for XLSX
- Material Components

### Build and run tutorial

To compile and run the app on your own device:

1. Clone the repository on your computer.
2. Open the project in Android Studio.
3. Create a `local.properties` file in the project root with the path to your Android SDK:
   ```
   sdk.dir=C:/Users/YourUser/AppData/Local/Android/Sdk
   ```
   On Linux or macOS, use the corresponding path for your system.
4. Sync the project with Gradle (Sync Project with Gradle Files button in Android Studio).
5. Connect an Android device with USB debugging enabled, or start an emulator.
6. Run the app from Android Studio (Run > Run 'app').
7. To generate a signed APK, go to Build > Generate Signed Bundle / APK and select your keystore. If you do not have one, create it in the same dialog.

### Installation

Download the APK from the latest release (v0.0.4b-Experimental) in the repository releases and install it on an Android device with USB debugging enabled, or transfer the file and install it manually.

### Current version

v0.0.4b-Experimental

### Licencia

Este programa es software libre: puedes redistribuirlo y/o modificarlo bajo los términos de la Licencia Pública General de GNU publicada por la Free Software Foundation, ya sea la versión 3 de la Licencia o (a tu opción) cualquier versión posterior.

Este programa se distribuye con la esperanza de que sea útil, pero SIN NINGUNA GARANTÍA; incluso sin la garantía implícita de COMERCIABILIDAD o IDONEIDAD PARA UN PROPÓSITO PARTICULAR. Consulta la Licencia Pública General de GNU para más detalles.

Deberías haber recibido una copia de la Licencia Pública General de GNU junto con este programa. Si no, consulta <https://www.gnu.org/licenses/>.

### License

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.

You should have received a copy of the GNU General Public License along with this program. If not, see <https://www.gnu.org/licenses/>.
