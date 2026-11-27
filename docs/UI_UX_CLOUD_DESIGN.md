# Diseño de UI/UX: créditos para escaneo en la nube

## 1. Alcance y decisiones de diseño

EscanerCSV es una app nativa de Android (Kotlin, Views, sin Compose) con dos modos de escaneo: offline (ML Kit o Tesseract, gratuito e ilimitado, menos preciso) y online (Google Document AI como motor principal, AWS Textract como secundario, pago por documento). No hay Google Play Billing ni compras dentro de la app. El usuario paga por créditos fuera de la app en https://paypal.me/RE0nline y el dueño activa los créditos manualmente tras revisar el comprobante.

Decisiones de diseño:

- Todo el flujo de créditos vive en la pantalla existente OpcionesFragment, en una sección nueva llamada Escaneo en la nube. No se agrega una pantalla aparte porque la navegación inferior ya tiene cinco destinos y añadir uno más encarece el cambio sin necesidad.
- Créditos restantes, modo en línea o sin conexión, motor cloud y estado de activación se guardan en SharedPreferences (mismo archivo que usa OpcionesFragment: escanercsv_prefs) y se leen en CameraFragment y GalleryFragment antes de exportar.
- Cada exportación con motor cloud gasta un crédito. La exportación local en modo sin conexión sigue siendo gratuita e ilimitada y no se modifica.
- El pago ocurre fuera de la app. La app solo abre el navegador en PayPal.me y prepara un correo para enviar el comprobante al dueño.
- ExportManager no cambia su firma pública. La validación de créditos ocurre antes de llamarlo, en los fragmentos, para no romper el flujo actual de exportación.

## 2. Pantallas clave (wireframes en ASCII)

### 2.1 Opciones: sección Escaneo en la nube

Se agrega al final de fragment_options.xml, debajo de los controles actuales de motor e idioma.

```
+----------------------------------------------------------------+
| Opciones                                                       |
|                                                                |
| Configura el motor de OCR y el idioma para el reconocimiento   |
| de texto.                                                      |
|                                                                |
| Motor de OCR                                                   |
| [ML Kit (Google)  v]                                           |
|                                                                |
| Idioma para MLKit                                              |
| [Español  v]                                                   |
|                                                                |
+---------------------- Escaneo en la nube ----------------------+
|                                                                |
| Modo en línea:  [activar]                                      |
| (desactivado = escaneo sin conexión, gratis e ilimitado)       |
|                                                                |
| Creditos restantes: 0                                          |
| Estado de activacion: pendiente de pago                        |
|                                                                |
| Motor para la nube                                             |
| [Google Document AI (principal)  v]                            |
|                                                                |
| [Comprar creditos]   [Enviar comprobante]   [Actualizar]       |
|                                                                |
| Los cambios se aplican al proximo escaneo.                     |
+----------------------------------------------------------------+
```

- `[activar]` es un Switch (o CheckBox) con id `switchModoNube`.
- `Creditos restantes` es un TextView con id `txtCreditosNube`.
- `Estado de activacion` es un TextView con id `txtEstadoActivacion` (valores: activo, pendiente de pago, sin creditos).
- `Motor para la nube` es un Spinner con id `spinnerMotorNube` y dos opciones: Google Document AI (principal) y AWS Textract (secundario).
- `[Comprar creditos]` abre el navegador en https://paypal.me/RE0nline. Id `btnComprarCreditos`.
- `[Enviar comprobante]` abre el cliente de correo para enviar el comprobante al dueño. Id `btnEnviarComprobante`.
- `[Actualizar]` consulta el estado de activación guardado y refresca los créditos en pantalla. Id `btnActualizarCreditos`.

### 2.2 Selector de motor cloud

El selector está integrado en la pantalla anterior (no es una pantalla aparte) para que el usuario elija el motor antes de escanear.

Opciones del Spinner `spinnerMotorNube`:

1. Google Document AI (principal) — valor `google`
2. AWS Textract (secundario) — valor `aws`

La selección se guarda inmediatamente en SharedPreferences y se usa en la próxima exportación con modo en línea.

### 2.3 Aviso de modo sin conexión (cámara y galería)

Cuando el modo en línea está desactivado, se muestra un banner fijo debajo de los botones de exportación en fragment_camera.xml y fragment_gallery.xml.

```
+---------------------------------------------------------------+
| Modo sin conexión activado. El escaneo es gratuito e          |
| ilimitado, pero menos preciso que el escaneo en la nube.      |
+---------------------------------------------------------------+
```

Id propuesto: `txtAvisoModoSinConexion`, visibility `gone` por defecto, se muestra cuando `switchModoNube` está desactivado.

### 2.4 Diálogos de exportación con motor cloud

Aparecen en CameraFragment y GalleryFragment cuando el usuario toca Guardar CSV o Ver CSV con el modo en línea activo.

Confirmación de descuento:

```
+---------------------------------------------------------------+
| Exportar en la nube                                           |
|                                                               |
| Se gastara 1 credito (quedan 3).                              |
| Motor: Google Document AI                                     |
|                                                               |
| [Continuar]          [Cambiar a modo sin conexión]   [Cancelar]|
+---------------------------------------------------------------+
```

Sin créditos disponibles:

```
+---------------------------------------------------------------+
| Sin creditos disponibles                                      |
|                                                               |
| No tienes creditos para exportar en la nube.                  |
|                                                               |
| Compra creditos en https://paypal.me/RE0nline y envía el      |
| comprobante al dueño para que active tus créditos.            |
|                                                               |
| [Abrir PayPal]   [Seguir sin conexión]   [Opciones]           |
+---------------------------------------------------------------+
```

## 3. Flujo de pantallas paso a paso

El flujo comienza cuando el usuario quiere exportar con el modo en línea y no tiene créditos.

Paso 1 — El usuario abre la app, va a Opciones y entra en la sección Escaneo en la nube. Activa Modo en línea, elige Google Document AI en el motor para la nube y ve Creditos restantes: 0 y Estado de activacion: pendiente de pago.

Paso 2 — El usuario va a Cámara o Galería, escanea un documento y toca Guardar CSV (o Ver CSV).

Paso 3 — El fragment detecta modo en línea y cero créditos. Muestra el diálogo Sin creditos disponibles con tres opciones: Abrir PayPal, Seguir sin conexión, Opciones.

Paso 4 — El usuario toca Abrir PayPal. Se abre el navegador del dispositivo en https://paypal.me/RE0nline. El usuario paga fuera de la app.

Paso 5 — El usuario vuelve a Opciones, toca Enviar comprobante. Se abre el cliente de correo con un mensaje borrador dirigido al dueño, donde puede adjuntar la captura o el comprobante del pago.

Paso 6 — El dueño revisa el comprobante fuera de la app y activa los créditos manualmente (por ejemplo, le envía un código de activación por correo o WhatsApp).

Paso 7 — El usuario regresa a Opciones, toca Actualizar (o canjea el código de activación) y ve Creditos restantes: 20 y Estado de activacion: activo.

Paso 8 — El usuario escanea otro documento y toca Guardar CSV. Aparece el diálogo de confirmación: Se gastara 1 credito (quedan 19). Motor: Google Document AI. Al tocar Continuar, se descuenta el crédito y se exporta.

Paso 9 — Cuando los créditos se agotan, el paso 3 se repite hasta que el usuario compre más créditos o vuelva al modo sin conexión.

## 4. Cambios mínimos en layouts y fragmentos

### 4.1 fragment_options.xml

Agregar al final del LinearLayout existente, sin mover los controles actuales:

- `switchModoNube` (Switch o CheckBox): activa o desactiva el modo en línea.
- `txtCreditosNube` (TextView): muestra Creditos restantes: X.
- `txtEstadoActivacion` (TextView): muestra el estado de activación.
- `spinnerMotorNube` (Spinner): Google Document AI o AWS Textract.
- `btnComprarCreditos` (Button): abre https://paypal.me/RE0nline en el navegador.
- `btnEnviarComprobante` (Button): abre el cliente de correo para enviar el comprobante al dueño.
- `btnActualizarCreditos` (Button): refresca créditos y estado desde SharedPreferences.

### 4.2 fragment_camera.xml y fragment_gallery.xml

Agregar un solo TextView por debajo de txtEstado (o al final del ScrollView):

- `txtAvisoModoSinConexion` (TextView, visibility `gone`): aviso de modo sin conexión.

No se mueven ni se renombran los IDs actuales (`btnGuardarCSV`, `btnVerCSV`, `btnOtraPasada`, `txtEstado`).

### 4.3 OptionsFragment.kt

- Leer y escribir las nuevas preferencias: `modo_nube` (booleano), `creditos_nube` (entero), `estado_activacion` (texto), `motor_nube` (texto: google o aws).
- Listener de `switchModoNube`: guarda el modo; el aviso de modo sin conexión se refleja al entrar a cámara y galería.
- Listener de `spinnerMotorNube`: guarda el motor elegido.
- `btnComprarCreditos`: `Intent(Intent.ACTION_VIEW, Uri.parse("https://paypal.me/RE0nline"))`.
- `btnEnviarComprobante`: `Intent(Intent.ACTION_SEND)` con destinatario del dueño y asunto Comprobante de pago EscanerCSV.
- `btnActualizarCreditos`: vuelve a leer las preferencias y actualiza `txtCreditosNube` y `txtEstadoActivacion`. Si se usa un código de activación, agregar un diálogo de texto para canjearlo.

### 4.4 EscanerCSVViewModel.kt

Agregar dos LiveData para que CameraFragment y GalleryFragment muestren el estado sin leer SharedPreferences directamente:

- `_creditosRestantes` / `creditosRestantes` (LiveData<Int>)
- `_estadoActivacion` / `estadoActivacion` (LiveData<String>)

Métodos `setCreditosRestantes(int)` y `setEstadoActivacion(String)`. Los fragmentos los observan en onResume o los leen directamente antes de exportar.

### 4.5 CameraFragment.kt y GalleryFragment.kt

Antes de llamar a `exportManager.exportarACsv` o `exportManager.compartirCSV`, ejecutar una validación:

1. Si el modo es sin conexión: continuar como siempre (gratis, sin descuento).
2. Si el modo es en línea y hay créditos: mostrar el diálogo de confirmación de descuento; si el usuario acepta, descontar un crédito y llamar al exportador.
3. Si el modo es en línea y no hay créditos: mostrar el diálogo Sin creditos disponibles y no llamar al exportador.

ExportManager conserva su firma pública actual (`contexto`, `actividad`, `viewModel`, `onEstado`, `onToast`). Las dos llamadas existentes por fragment (`exportarACsv` y `compartirCSV`) siguen funcionando igual; solo se agrega la validación delante en el fragment. Si se quiere centralizar, se puede agregar un callback opcional al constructor de ExportManager sin romper las llamadas existentes.

### 4.6 strings.xml

Migrar los nuevos mensajes a strings.xml en lugar de escribirlos hardcodeados (hoy solo tiene app_name):

- titulo_seccion_nube
- modo_en_linea
- modo_sin_conexion
- creditos_restantes
- activacion_pendiente
- activacion_activa
- activacion_sin_creditos
- motor_google
- motor_aws
- comprar_creditos
- enviar_comprobante
- actualizar_creditos
- aviso_sin_conexion
- dialogo_sin_creditos_titulo
- dialogo_sin_creditos_mensaje
- dialogo_confirmacion_titulo
- btn_abrir_paypal
- btn_seguir_sin_conexion
- btn_opciones
- btn_continuar
- btn_cancelar
- url_paypal (https://paypal.me/RE0nline)

## 5. Copy recomendada en español

Mensajes concretos para mostrar al usuario, todos en español y sin tecnicismos innecesarios:

- Pantalla de opciones: "Creditos restantes: 0", "Estado de activacion: pendiente de pago", "Motor para la nube: Google Document AI (principal)".
- Aviso offline: "Modo sin conexión activado. El escaneo es gratuito e ilimitado, pero menos preciso que el escaneo en la nube."
- Botón comprar: "Comprar créditos".
- Botón comprobante: "Enviar comprobante de pago".
- Botón actualizar: "Actualizar créditos".
- Diálogo sin créditos: "No tienes créditos disponibles. Compra créditos en https://paypal.me/RE0nline y envía el comprobante al dueño para que active tus créditos."
- Botones del diálogo: "Abrir PayPal", "Seguir sin conexión", "Opciones".
- Confirmación de descuento: "Se gastará 1 crédito (quedan %d). Motor: %s. ¿Exportar en la nube?" con botones "Continuar", "Cambiar a modo sin conexión", "Cancelar".
- Éxito de exportación: "Exportado en la nube con %s. Créditos restantes: %d."
- Sin respuesta del dueño: "Tus créditos aún no se han activado. Espera la confirmación del dueño o escríbele de nuevo."

## 6. Estados y manejo de errores

| Estado | Pantalla | Mensaje al usuario | Acción |
| Sin créditos, modo en línea | Diálogo al exportar | No tienes créditos disponibles | Abrir PayPal, seguir sin conexión o ir a Opciones |
| Créditos mayor que cero, modo en línea | Diálogo al exportar | Se gastará 1 crédito (quedan X) | Continuar o cancelar |
| Modo sin conexión | Banner en cámara/galería | Modo sin conexión activado. El escaneo es gratuito e ilimitado, pero menos preciso que el escaneo en la nube. | Exportar gratis sin descuento |
| Activación pendiente | Opciones | Estado de activación: pendiente de pago | Esperar o enviar comprobante |
| Error al leer créditos | Opciones | No se pudieron consultar los créditos | Reintentar al entrar a Opciones |

Evitar mostrar errores técnicos (códigos de HTTP, nombres de API, claves). Todo error se traduce a un mensaje breve en español con una acción clara.

Notas de implementación: el pago y la activación ocurren fuera de la app; la app no puede verificar el pago por sí misma, por tanto el estado activo solo se refleja cuando el dueño activa los créditos manualmente y el usuario refresca la pantalla de Opciones (o canjea un código de activación).
