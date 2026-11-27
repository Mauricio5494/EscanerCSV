# Auditoria de codigo — EscanerCSV

## Alcance y metodo

Se audito la rama main del proyecto Android EscanerCSV en
/home/sparky/AndroidStudioProjects/EscanerCSV. Los archivos revisados fueron:

- app/src/main/java/com/MGP/escanercsv/ExportManager.kt
- app/src/main/java/com/MGP/escanercsv/CsvTableBuilder.kt
- app/src/main/java/com/MGP/escanercsv/CameraFragment.kt
- app/src/main/java/com/MGP/escanercsv/GalleryFragment.kt
- app/src/main/java/com/MGP/escanercsv/OcrManager.kt (ruta real: .../ocr/OcrManager.kt)
- app/src/main/java/com/MGP/escanercsv/ocr/OcrMlkit.kt
- app/src/main/java/com/MGP/escanercsv/ocr/OcrTesseract.kt
- app/src/main/java/com/MGP/escanercsv/EscanerCSVViewModel.kt

Ademas se revisaron AndroidManifest.xml, app/build.gradle.kts, DeteccionHojaCalculo.kt,
OcrPreprocessor.kt, TablaEstiloDetector.kt, EstiloTabla.kt, OptionsFragment.kt y
MainActivity.kt para tener el contexto de red, hilos, permisos y estado.

El modulo de integracion cloud (Google Document AI y AWS Textract con posible backend
intermedio) aun no existe. Esta auditoria documenta los hallazgos del codigo actual que
afectan ese futuro modulo y establece una lista de verificacion para el nuevo código.

Criterio de severidad:

- Alta: bloquea el lanzamiento en produccion, expone datos o genera fallas de seguridad.
- Media: afecta la estabilidad, el rendimiento o la experiencia del usuario.
- Baja: ajuste de codigo o buena práctica pendiente.

## A) Hallazgos del codigo base que afectan la integracion cloud

| Archivo:linea | Riesgo | Severidad | Accion recomendada |
|---------------|--------|-----------|--------------------|
| AndroidManifest.xml:5-10 | Falta `android.permission.INTERNET`. Sin él no se puede llamar a Document AI, Textract ni a ningun backend intermedio. | Alta | Agregar el permiso de Internet y revisar los permisos de almacenamiento para la versión mínima soportada. |
| AndroidManifest.xml:16 | `android:allowBackup="true"` expide SharedPreferences y archivos internos mediante adb backup. | Alta | Poner `allowBackup="false"` o excluir los archivos con creditos y claves. |
| AndroidManifest.xml | No existe network-security-config ni `usesCleartextTraffic="false"` definido. Las llamadas cloud podrían ir en claro. | Alta | Agregar archivo de configuracion de seguridad de red con tráfico claro prohibido y el dominio del backend de confianza. |
| app/build.gradle.kts:44-81 | No hay cliente HTTP (OkHttp, Retrofit, Coil, etc.) ni ninguna dependencia de red declarada. | Alta | Agregar un cliente HTTP con timeouts y usarlo exclusivamente para las llamadas cloud. |
| CameraFragment.kt:220-225 | `java.lang.Thread` lanzado sin control para la deteccion de hoja de calculo; no hay grupo de hilos, ni cancelacion, ni seguimiento de errores. | Media | Reemplazar por un Executor o coroutines con alcance vinculado al ciclo de vida; lo mismo exigira el código cloud. |
| CameraFragment.kt:324-351 y GalleryFragment.kt:447-474 | El OCR corre en un `java.lang.Thread` crudo y llama a `Tasks.await` (OcrMlkit.kt:40) sin tiempo de espera. Si MLKit no responde, el hilo queda bloqueado indefinidamente. | Alta | Envolver el reconocimiento en coroutine con timeout y reintentos; aplicar el mismo patron a las peticiones cloud. |
| CameraFragment.kt:122-124 y GalleryFragment.kt:132-134 | Uso de `ProgressDialog`, obsoleto desde API 28 y modal; bloquea la interaccion durante el proceso. | Media | Sustituir por un indicador de progreso en el layout (ProgressBar o CircularProgressIndicator). |
| CameraFragment.kt:305-311 y GalleryFragment.kt:411-417 | `cargarBitmapDesdeUri` decodifica el bitmap a resolucion completa sin `inSampleSize`. Una foto de camara moderna puede provocar OutOfMemoryError. | Alta | Decodificar con muestreo adecuado al tamaño de vista y limitar el ancho/alto maximo antes de procesar o subir. |
| TablaEstiloDetector.kt:39, 72, 94-104 | Cuando el bitmap cabe en 1000 px, `reducirParaAnalisis` devuelve la misma instancia y `detectarEstilo` la recicla al final, mientras un ImageView todavia la muestra. | Media | Nunca reciclar un bitmap que no sea propiedad exclusiva del proceso; crear una copia antes de reciclar. |
| OcrPreprocessor.kt:22-51 | Asigna dos arrays de enteros de `ancho * alto` sin limite de tamano; en imagenes grandes consume mucha memoria y aumenta el riesgo de OOM. | Media | Acotar la dimensión maxima de la imagen antes de binarizar y reutilizar buffers cuando sea posible. |
| OcrManager.kt:88-98 | El `ReentrantLock` se mantiene durante todo el reconocimiento; una llamada cloud de varios segundos serializa todo el OCR y bloquea el cambio de motor. | Media | Liberar el candado durante el trabajo costoso o usar un candado solo para cambiar el motor, no para reconocer. |
| OcrMlkit.kt:40 y OcrMlkit.kt:70 | `Tasks.await` sin timeout y `ultimoTextoReconocido` mutable leido desde otro hilo sin sincronizacion. | Media | Agregar timeout a la tarea de MLKit y proteger el estado ultimo con sincronizacion o flujo seguro. |
| OcrTesseract.kt:56-58 | Copia los archivos `.traineddata` de assets mediante reflexion sobre `AssetManager.open`; es frágil ante cambios de version de la API o de Gradle. | Baja | Sustituir por `contexto.assets.open` directo o empaquetar los modelos de forma estable. |
| OcrTesseract.kt:81-98 | Lee el idioma de SharedPreferences dentro de `reconocer` y hace `baseApi.end()` / `baseApi.init()` sin candado propio. | Media | Mover la seleccion de idioma a la inicializacion del motor y proteger el cambio de idioma con el candado de OcrManager. |
| EscanerCSVViewModel.kt:12-16 | `_textoDetectado` y `_estiloTabla` se exponen como `MutableLiveData` (no solo de lectura); cualquier observador puede escribirlos. | Baja | Exponerlos como `LiveData` de solo lectura y permitir escritura solo mediante metodos del ViewModel. |
| EscanerCSVViewModel.kt:19-20 y ExportManager.kt:510, 542, 573, 607, 650, 693 | El ViewModel guarda URI generadas con `Uri.fromFile`, exponiendo rutas reales de archivo a otras aplicaciones. | Media | Usar `FileProvider.getUriForFile` de forma consistente y no guardar rutas absolutas en el estado. |
| ExportManager.kt:479-514 y 549-578 | `FileOutputStream` y `OutputStreamWriter` no se cierran en bloque `finally` ni con `use`; si falla una escritura el stream puede quedarse abierto. | Baja | Usar `use` para todos los streams de salida y verificar que el archivo se escribio completo antes de avisar al usuario. |
| GalleryFragment.kt:237-274 | El `Cursor` de MediaStore se cierra despues del bucle; si ocurre una excepcion dentro del bucle antes del cierre, el cursor puede quedarse abierto. | Baja | Cerrar el cursor en bloque `finally` o con `use`. |
| CsvTableBuilder.kt:88-99 | Parte el texto de cada elemento por `;` sin considerar que el dato real pueda contener ese caracter; puede fragmentar celdas incorrectamente. | Baja | Revisar la logica de particionado cuando se consuman resultados de cloud que ya traen celdas estructuradas. |
| DeteccionHojaCalculo.kt:28-62 | Crea su propio reconocedor MLKit en cada invocacion sin cerrarlo, y el `CountDownLatch` de 8 segundos bloquea al hilo que lo llama. | Media | Reutilizar el reconocedor de OcrManager y ejecutar la deteccion sin bloquear al llamante. |
| No aplica (gap de diseno) | No existe sistema de creditos, saldo de usuario ni registro de pagos; el modulo cloud partira de cero en este aspecto. | Informativa | Definir el modelo de creditos antes de integrar Document AI / Textract (ver seccion B). |

## B) Puntos de control para el nuevo codigo cloud

Lista de verificacion antes de enviar a produccion.

### Manejo de API keys y secretos

- [ ] Las claves de Google Document AI y AWS Textract no se escriben en el codigo fuente ni en `strings.xml`.
- [ ] Las claves se almacenan en `EncryptedSharedPreferences` respaldado por Android Keystore, o bien se obtienen de un backend intermedio y nunca viajan embebidas en el APK.
- [ ] Las claves nunca se confirman en git; se inyectan en tiempo de compilacion por variante de build o se descargan del servidor propio.
- [ ] El código lee los secretos mediante una capa de inyeccion de dependencias o constructor, no directamente desde SharedPreferences en los fragmentos.
- [ ] Existe un procedimiento de rotacion de claves y revocacion inmediata en caso de sospecha de fuga.

### Comunicacion de red: timeouts, reintentos y errores

- [ ] `android.permission.INTERNET` declarado en `AndroidManifest.xml`.
- [ ] Configuracion de seguridad de red activa: trafico claro prohibido, solo HTTPS, y dominio del backend (o de Google/AWS) como de confianza.
- [ ] Cada llamada HTTP tiene tiempo de espera de conexion (por ejemplo 10 s) y de lectura (por ejemplo 30 s).
- [ ] Los reintentos usan backoff exponencial con numero maximo definido y son idempotentes (un mismo documento no se envia dos veces si la primera respuesta fue ambigua).
- [ ] Se manejan explícitamente HTTP 401, 403, 429 y 5xx con mensajes al usuario sin dejar la UI bloqueada.
- [ ] Las respuestas JSON malformadas (campo faltante, tipo incorrecto, cuerpo vacio) se validan antes de usarse y no provocan cierre de la app.
- [ ] Todas las peticiones de red corren en segundo plano con coroutines o WorkManager y se cancelan al cerrar la pantalla o la actividad.
- [ ] Las imagenes se envian al backend escaladas y comprimidas (JPEG con calidad y dimensiones limitadas), nunca el Bitmap completo en memoria.

### Limpieza de Bitmaps y fugas de memoria al enviar imagenes al backend

- [ ] `BitmapFactory.decodeOptions.inSampleSize` o `ImageDecoder` con muestreo para imagenes de camara y galeria.
- [ ] `bitmap.recycle()` solo se aplica a bitmaps creados por la app, nunca a un bitmap que un `ImageView` sigue mostrando.
- [ ] `OcrPreprocessor` acota la dimension maxima antes de crear arrays de pixeles.
- [ ] La subida a cloud se hace desde un archivo temporal comprimido en disco, no desde un Bitmap retenido en RAM.
- [ ] Se prueba con una imagen de 12 MP en un dispositivo de RAM baja para descartar OutOfMemoryError.

### Almacenamiento persistente y seguro de creditos del usuario

- [ ] El saldo de creditos se guarda en `EncryptedSharedPreferences` o en un archivo cifrado, no en `SharedPreferences` plano de `escanercsv_prefs`.
- [ ] El saldo real se lee del backend tras autenticar al usuario; la copia local es solo caché.
- [ ] La activacion post-PayPal se confirma mediante webhook del servidor o consulta manual al backend antes de sumar creditos; el cliente nunca se fia solo de lo que dice la app.
- [ ] La operacion "descontar credito" es atomica: verificar saldo suficiente, generar el documento, descontar el credito y revertir si la generacion falla.
- [ ] Se registra una bitacora de cada descuento (fecha, servicio cloud, identificador de documento, saldo antes y despues).

### Validacion de que el documento se generó correctamente antes de descontar un credito

- [ ] El archivo devuelto por el cloud se valida antes de descontar: el XLSX se abre con Apache POI sin errores, el CSV no esta vacio y la respuesta HTTP fue 200 con cuerpo no nulo.
- [ ] Si el backend devuelve error o el documento esta corrupto, no se descuenta el credito y se ofrece reintento o reembolso.
- [ ] Se verifica la coherencia del XLSX generado por el cloud (numero de filas y columnas esperado) frente a los datos recibidos.

### Permisos de Internet y almacenamiento en AndroidManifest.xml

- [ ] `android.permission.INTERNET` presente.
- [ ] `READ_MEDIA_IMAGES` y, para versiones menores a Tiramisu, `READ_EXTERNAL_STORAGE` con `maxSdkVersion="32"`.
- [ ] `android:usesCleartextTraffic="false"` o network-security-config equivalente.
- [ ] `android:allowBackup="false"` o reglas de exclusión para los archivos con creditos y claves.

### Generacion de XLSX con Apache POI desde datos recibidos del backend

- [ ] El XLSX recibido del cloud se valida como archivo ZIP valido (magia `PK`) antes de pasarlo a Apache POI.
- [ ] El XLSX de cloud mantiene coherencia con el generador local (`ExportManager.generarXlsx`): mismos encabezados, orden de columnas y formato de celdas.
- [ ] `workbook.close()` y todos los streams se cierran con `use` para evitar fugas de descriptores de archivo.
- [ ] Si el cloud falla, la app genera el XLSX localmente con MLKit o Tesseract y avisa al usuario del modo usado.

### Diferencia de comportamiento entre modo offline (MLKit/Tesseract) y online (cloud)

- [ ] El usuario elige de forma explícita el modo offline (MLKit o Tesseract) u online (Document AI / Textract).
- [ ] Sin conexion a internet, la app funciona completamente en modo offline y informa que el cloud no esta disponible.
- [ ] La estructura de tabla (`CsvTableBuilder`) funciona con el objeto `Text` de MLKit en modo local y con las coordenadas devueltas por el backend en modo cloud, mapeando a la misma estructura interna.
- [ ] El estilo de tabla (`TablaEstiloDetector`) se calcula localmente a partir del bitmap en ambos modos.
- [ ] Las diferencias de precision entre MLKit, Tesseract, Document AI y Textract se documentan y se muestra el nivel de confianza en la UI.
