# Integración con OCR en la nube: Google Document AI y AWS Textract

> Proyecto: EscanerCSV (Android nativo, Kotlin, Views)  
> Objetivo: Enviar una imagen de documento desde la app, obtener la estructura de tabla (celdas con coordenadas) y devolver XLSX o JSON al usuario.  
> Principio de seguridad: **nunca exponer API keys ni credenciales en el APK**. Toda llamada a la nube se hace a través de un backend intermedio ligero.

---

## 1. Arquitectura recomendada

```
[App Android (Kotlin/Views)]
        │ HTTPS + autenticación de app (JWT / API key de app)
        ▼
[Backend intermedio ligero]  <-- aquí residen las credenciales de la nube (env vars / Secret Manager)
        │ (Python FastAPI/Flask o Node.js Express)
        ▼
[Google Document AI  |  AWS Textract]  (API cloud)
        ▼
[Backend]  → normaliza respuesta → JSON de celdas / XLSX
        ▼
[App Android]  → muestra tabla / exporta CSV/XLSX
```

**¿Por qué backend intermedio?**
- Las API keys/credenciales de Google Cloud y AWS no viajan al dispositivo.
- El backend puede normalizar la respuesta distinta de cada proveedor a un contrato único (JSON de celdas).
- Posibilidad de cachear, reintentar, comprimir imágenes y aplicar cuotas por usuario.

---

## 2. Autenticación y manejo seguro de API keys

### 2.1 Regla de oro

Nunca embeber `API_KEY`, `GOOGLE_APPLICATION_CREDENTIALS`, `AWS_ACCESS_KEY_ID` ni `AWS_SECRET_ACCESS_KEY` en el APK, en `res/values/strings.xml`, ni en el código Kotlin. Un APK se decompila fácilmente y las credenciales se filtran.

### 2.2 Google Document AI

- Autenticación mediante **cuenta de servicio** o **Application Default Credentials (ADC)** en el backend.
- Scope OAuth requerido: `https://www.googleapis.com/auth/cloud-platform`.
- Permiso IAM necesario en el backend: `documentai.processors.processOnline` (o `documentai.processorVersions.processOnline`).
- El cliente móvil **no** autentica contra Google directamente; se autentica contra tu backend (JWT o API key de tu propio backend).

Referencias:
- https://docs.cloud.google.com/document-ai/docs/setup
- https://docs.cloud.google.com/docs/authentication/provide-credentials-adc
- https://docs.cloud.google.com/docs/authentication/rest
- https://docs.cloud.google.com/document-ai/docs/access-control/iam-roles

### 2.3 AWS Textract

- Autenticación mediante **AWS SigV4** sobre IAM en el backend.
- Credenciales: `AWS_ACCESS_KEY_ID` + `AWS_SECRET_ACCESS_KEY` de un usuario IAM con el mínimo privilegio (solo `textract:DetectDocumentText` y `textract:AnalyzeDocument`), o mejor, un **IAM role** si el backend corre en AWS (EC2, ECS, Lambda).
- El cliente móvil **no** llama a AWS directamente.

Referencias:
- https://docs.aws.amazon.com/textract/latest/dg/API_DetectDocumentText.html
- https://docs.aws.amazon.com/textract/latest/dg/API_AnalyzeDocument.html

### 2.4 Autenticación app → backend

- El backend expone un endpoint (p. ej. `POST /api/scan`).
- El móvil envía un token de sesión (JWT obtenido tras login) o una API key propia del backend (generada y rotada por ti, distinta de las de Google/AWS).
- Usar siempre HTTPS (TLS 1.2+). Validar el certificado del servidor en Android.

---

## 3. Endpoints y formato de solicitud/respuesta

### 3.1 Google Document AI — `processDocument`

**Endpoint REST:**
```
POST https://documentai.googleapis.com/v1/{name}:process
```
donde `{name}` = `projects/{project}/locations/{location}/processors/{processor}` (o con `/processorVersions/{processorVersion}`).

**Cuerpo de solicitud (resumen):**
```json
{
  "inlineDocument": {
    "content": "<base64 de la imagen>",
    "mimeType": "image/jpeg"
  },
  "processOptions": { "ocrConfig": { ... } },
  "fieldMask": "text,entities,pages,tables"
}
```
La unión `source` acepta uno de: `inlineDocument`, `rawDocument` o `gcsDocument`.

**Respuesta (`ProcessResponse`):**
- `document`: contiene `entities`, `pages`, `tables`, `table.rows`, `table.cells`, `boundingBox`, `confidence`, `layout`, `textAnchor`.
- Cada celda tiene texto, coordenadas (bounding box normalizado 0-1 o en píxeles), confianza y referencias de fila/columna.

Referencias:
- https://docs.cloud.google.com/document-ai/docs/reference/rest/v1/projects.locations.processors/process
- https://docs.cloud.google.com/document-ai/docs/reference/rest/v1/ProcessResponse
- https://docs.cloud.google.com/document-ai/docs/reference/rest/v1/Document
- https://docs.cloud.google.com/document-ai/docs/processors-list
- https://docs.cloud.google.com/document-ai/docs/regions

### 3.2 AWS Textract

#### 3.2.1 DetectDocumentText (solo texto, líneas y palabras)

```
POST https://textract.<region>.amazonaws.com/
```
(AWS usa SigV4 sobre el endpoint regional del servicio.)

**Solicitud:**
```json
{
  "Document": {
    "Bytes": "<blob / base64 de la imagen>",
    // o "S3Object": { "Bucket": "...", "Name": "..." }
  }
}
```

**Respuesta:** array de `Block` con `BlockType` (`PAGE`, `LINE`, `WORD`), `Geometry` (`BoundingBox` con `Height/Left/Top/Width`, `Polygon` con puntos `X/Y`, `RotationAngle`), `Confidence`, `Id`, `Page`, `Relationships`, `RowIndex`, `ColumnIndex`, `RowSpan`, `ColumnSpan`, `Text`, `SelectionStatus`, `TextType`.

#### 3.2.2 AnalyzeDocument (tablas y formularios)

**Solicitud:**
```json
{
  "Document": { "Bytes": "<blob>" },
  "FeatureTypes": ["TABLES", "FORMS"]
}
```
(también: `QUERIES`, `SIGNATURES`, `LAYOUT`)

**Respuesta:** array de `Block` donde `BlockType` puede ser `TABLE`, `CELL`, `KEY_VALUE_SET`, `WORD`, `LINE`, `TABLE`, etc. Para tablas:
- `TABLE`: bloque de la tabla completa.
- `CELL`: una celda, con `RowIndex`, `ColumnIndex`, `RowSpan`, `ColumnSpan`, `Geometry` (BoundingBox + Polygon), y `Relationships` de tipo `CHILD` que apuntan a bloques `WORD` con el texto de la celda.

Límites clave (síncrono): máximo **10 MB** por documento; formatos JPEG, PNG, PDF, TIFF. Para PDF grandes usar operación asíncrona (`StartDocumentAnalysis`, hasta 500 MB).

Errores comunes: `BadDocumentException`, `DocumentTooLargeException`, `UnsupportedDocumentException`, `ProvisionedThroughputExceededException`, `ThrottlingException`, `AccessDeniedException`.

Referencias:
- https://docs.aws.amazon.com/textract/latest/dg/API_DetectDocumentText.html
- https://docs.aws.amazon.com/textract/latest/dg/API_AnalyzeDocument.html
- https://docs.aws.amazon.com/textract/latest/dg/limits.html
- https://aws.amazon.com/textract/pricing/

---

## 4. Precios y niveles gratuitos

### 4.1 AWS Textract (precios por página, región us-west-2 / us-east-1 como referencia)

| Operación | Precio (primeras 1M) | Precio (tras 1M) | Free tier (3 meses, nuevos clientes) |
|---|---|---|---|
| Detect Document Text | $0,0015 / página | $0,0006 / página | 1.000 páginas/mes |
| Analyze Document — Tables | $0,015 / página | $0,010 / página | 100 páginas/mes |
| Analyze Document — Forms | $0,05 / página | $0,04 / página | 100 páginas/mes |
| Analyze Document — Layout | gratis si va con Tables | — | 100 páginas/mes |
| Analyze Document — Signatures | $0,0035 / página | $0,0014 / página | 1.000 páginas/mes |
| Analyze Expense | $0,01 / página | $0,008 / página | 100 páginas/mes |
| Analyze ID | $0,025 (hasta 100K) | $0,01 | 100 páginas/mes |

Ejemplo: 2M páginas con Tables + Forms ≈ $15.000 + $10.000 + $50.000 + $40.000 = $115.000.

Referencia: https://aws.amazon.com/textract/pricing/ y calculadora https://calculator.aws/#/createCalculator/Textract

### 4.2 Google Document AI

Google Document AI se factura por procesador y volumen (por página / por 1.000 unidades, con rangos de volumen y descuentos por compromiso). Existe un nivel gratuito con créditos mensuales para nuevos clientes. Los precios exactos varían por procesador (Document OCR, Layout Parser, Form Parser, OCR) y por región.

**No embutas cifras exactas sin verificar:** consulta la página oficial antes de presupuestar.

Referencia: https://cloud.google.com/document-ai/pricing

---

## 5. Diferencias clave para extracción de tablas

| Aspecto | Google Document AI | AWS Textract |
|---|---|---|
| Procesador/operación para tablas | **Layout Parser** (texto, tablas, listas, fragmentos con contexto) y **Form Parser** (tablas simples + KVP + casillas, modelo de tabla mejorado) | **AnalyzeDocument** con `FeatureTypes: ["TABLES"]` |
| Document OCR (solo texto) | Extrae texto + manuscrito, 200+ idiomas, calidad de documento. **No extrae tablas ni celdas con coordenadas.** | DetectDocumentText: solo texto (líneas/palabras), sin estructura de tabla |
| Respuesta de celdas | `document.tables`, `table.rows`, `table.cells`, `boundingBox`, `confidence`, `textAnchor` | Bloques `TABLE` y `CELL` con `RowIndex/ColumnIndex/RowSpan/ColumnSpan` + `Geometry` + `Relationships` (CHILD → WORD) |
| Coordenadas | Bounding box y layout por celda | BoundingBox + Polygon (puntos X/Y) por celda |
| Relaciones texto-celda | vía `textAnchor` / layout | vía `Relationships` de tipo `CHILD` que enlazan CELL → WORD |
| Handwriting | Document OCR soporta manuscrito | Soporte limitado a texto impreso (mejor con Queries/Adapters) |
| Síncrono vs asíncrono | `processOnline` (síncrono) | AnalyzeDocument síncrono (10 MB); `StartDocumentAnalysis` asíncrono (500 MB) |

**Recomendación para tablas:**
- Google: usar **Layout Parser** (mejor para tablas y listas) o **Form Parser** si también necesitas KVP y casillas.
- AWS: usar **AnalyzeDocument** con `TABLES` (da CELL con fila/columna y geometría). DetectDocumentText no sirve para tablas.

---

## 6. Flujo recomendado: app → backend → cloud → backend → app

1. El usuario toma/elige una imagen en la app Android.
2. La app comprime/redimensiona la imagen (ver sección 7) y la sube por `multipart/form-data` a `POST /api/scan` del backend, enviando su token de sesión.
3. El backend valida el token, lee la imagen, y llama a Google Document AI (`process`) o AWS Textract (`AnalyzeDocument` con `TABLES`) usando sus credenciales guardadas en variables de entorno / Secret Manager.
4. El backend normaliza la respuesta del proveedor a un contrato único: lista de celdas `{row, col, text, x, y, width, height, confidence, page}`.
5. Opcional: el backend genera un archivo `.xlsx` (o `.csv`) con las celdas.
6. El backend responde al móvil con JSON de celdas y, opcionalmente, una URL de descarga del XLSX.
7. La app muestra la tabla y permite exportar/abrir el XLSX.

---

## 7. Consideraciones: tamaño de imagen, timeouts, reintentos y errores de red

### 7.1 Tamaño de imagen

- AWS Textract síncrono: máximo 10 MB. Google Document AI tiene límites similares según el procesador/región.
- Antes de subir, redimensionar a un ancho máximo razonable (p. ej. 1600–2048 px) y comprimir JPEG a calidad 80–85. Esto reduce ancho de banda, tiempo y costo (se paga por página/documento).
- Convertir a JPEG o PNG (formatos soportados por ambos).

### 7.2 Timeouts

- Cliente Android: timeout de lectura entre 30 y 60 s para la llamada al backend (el backend a su vez llama a la nube).
- Backend → cloud: usar el timeout del SDK (Document AI / Textract). Para documentos grandes considerar la operación asíncrona de AWS y sondear (`GetDocumentAnalysis`).

### 7.3 Reintentos

- Implementar **reintentos con backoff exponencial** ante `ThrottlingException` (AWS), `429 Too Many Requests`, `500 InternalServerError`, `503 ServiceUnavailable`, y errores de red transientes (`IOException`, `SocketTimeoutException`).
- No reintentar automáticamente ante `400 BadDocumentException`, `403 AccessDeniedException`, `401` (errores del cliente: no se solucionan reintentando).
- Límite: 3–5 reintentos máximo con jitter.

### 7.4 Manejo de errores de red

- Capturar `UnknownHostException`, `ConnectException`, `SocketTimeoutException` (no hay conexión).
- Mostrar mensaje amable al usuario ("No se pudo conectar al servidor. Revisa tu conexión e inténtalo de nuevo").
- Guardar la imagen localmente y permitir reintentar más tarde (cola de subida pendiente).
- Registrar errores en el backend con correlationId para depurar llamadas fallidas a Google/AWS.

---

## 8. Dependencias sugeridas para el backend

### 8.1 Python (FastAPI recomendado)

```
fastapi
uvicorn
python-multipart
google-cloud-documentai        # para Google Document AI
boto3                          # para AWS Textract
openpyxl                       # para generar XLSX (opcional)
pydantic-settings              # variables de entorno
python-jose[cryptography]      # validar JWT de app (opcional)
```

### 8.2 Node.js (Express)

```
express
multer                       # recibir multipart (imagen)
@google-cloud/documentai     # Google Document AI
@aws-sdk/client-textract     # AWS Textract v3 (SDK modular)
xlsx                         # generar XLSX (opcional)
dotenv                       # variables de entorno
jsonwebtoken                 # validar JWT de app (opcional)
```

### 8.3 Android (Kotlin, app)

```
implementation "com.squareup.okhttp3:okhttp:4.x.x"
implementation "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.x.x"
// o, alternativamente, Retrofit + converter-gson
implementation "com.squareup.retrofit2:retrofit:2.x.x"
implementation "com.squareup.retrofit2:converter-gson:2.x.x"
implementation "com.google.code.gson:gson:2.x.x"
```

Nota: el proyecto actual es Views (no Jetpack Compose). Usar `ViewModel` + `LiveData`/`StateFlow` o coroutines directamente para la UI.

---

## 9. Pseudocódigo de ejemplo

### 9.1 Android (Kotlin) — subir imagen y recibir celdas

```kotlin
// Modelo de respuesta del backend (contrato único, independiente del proveedor)
data class Cell(
    val row: Int,
    val col: Int,
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val confidence: Float,
    val page: Int = 1
)

data class ScanResponse(
    val cells: List<Cell>,
    val xlsxUrl: String? = null
)

// Servicio de red (OkHttp + coroutines)
class ScanService(private val client: OkHttpClient) {
    suspend fun scanImage(file: File, jwt: String): Result<ScanResponse> {
        return try {
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "documento.jpg",
                    RequestBody.create(file, FileKt.mediaType("image/jpeg")))
                .build()

            val request = Request.Builder()
                .url("https://tu-backend.com/api/scan")
                .header("Authorization", "Bearer $jwt")
                .post(requestBody)
                .timeout(60, TimeUnit.SECONDS)
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val gson = Gson()
            val scanResponse = gson.fromJson(response.body!!.charStream(), ScanResponse::class.java)
            Result.success(scanResponse)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

// Uso en ViewModel con reintento simple
class ScanViewModel : ViewModel() {
    private val service = ScanService(OkHttpClient())
    fun scan(file: File, jwt: String) = viewModelScope.launch {
        var attempt = 0
        val maxAttempts = 3
        while (attempt < maxAttempts) {
            attempt++
            val result = service.scanImage(file, jwt)
            if (result.isSuccess) {
                _ui.value = Ui.Success(result.getOrThrow())
                return@launch
            }
            val e = result.exceptionOrNull()!!
            if (!isRetryable(e) || attempt == maxAttempts) {
                _ui.value = Ui.Error(e.message ?: "Error desconocido")
                return@launch
            }
            delay((1L shl attempt) * 1000L)
        }
    }
}

private fun isRetryable(e: Exception): Boolean =
    e is SocketTimeoutException || e is IOException || e is HttpException
```

### 9.2 Backend en Python (FastAPI) — ejemplo con Google Document AI

```python
import os, base64
from fastapi import FastAPI, UploadFile, File, Depends, HTTPException, status
from google.cloud import documentai_v1 as documentai
from pydantic import BaseSettings

class Settings(BaseSettings):
    GOOGLE_PROJECT_ID: str
    GOOGLE_LOCATION: str = "us"
    GOOGLE_PROCESSOR_ID: str  # Layout Parser o Form Parser

settings = Settings()
app = FastAPI()

@app.post("/api/scan")
async def scan(file: UploadFile = File(...), authorization: str = Depends(...)):
    # 1. validar JWT de la app (omitido por brevedad)
    contents = await file.read()

    # 2. opcional: redimensionar/comprimir aquí (Pillow) si supera cierto MB

    # 3. llamar a Document AI
    client = documentai.DocumentProcessorServiceClient()
    name = f"projects/{settings.GOOGLE_PROJECT_ID}/locations/{settings.GOOGLE_LOCATION}/processors/{settings.GOOGLE_PROCESSOR_ID}"
    raw_document = documentai.RawDocument(
        content=contents,
        mime_type=file.content_type or "image/jpeg",
    )
    request = documentai.ProcessRequest(name=name, raw_document=raw_document)
    result = client.process_document(request=request)
    document = result.document

    # 4. normalizar a celdas (contrato único)
    cells = []
    for table in document.tables:
        for row in table.rows:
            for cell in row.cells:
                bbox = cell.layout.bounding_box
                cells.append({
                    "row": ...,
                    "col": ...,
                    "text": cell.layout.text_anchor.content,
                    "x": bbox.vertices[0].x,
                    "y": bbox.vertices[0].y,
                    "width": ..., "height": ...,
                    "confidence": cell.confidence,
                    "page": cell.page_number,
                })

    # 5. opcional: generar XLSX con openpyxl y subir a storage, devolver URL
    return {"cells": cells, "xlsxUrl": None}
```

### 9.3 Backend en Python (boto3) — ejemplo con AWS Textract

```python
import os, boto3
from fastapi import FastAPI, UploadFile, File

app = FastAPI()
textract = boto3.client("textract", region_name=os.getenv("AWS_REGION", "us-east-1"))

@app.post("/api/scan")
async def scan(file: UploadFile = File(...)):
    contents = await file.read()
    response = textract.analyze_document(
        Document={"Bytes": contents},
        FeatureTypes=["TABLES", "FORMS"],
    )

    blocks = {b["Id"]: b for b in response["Blocks"]}
    cells = []
    for b in response["Blocks"]:
        if b["BlockType"] == "CELL":
            geo = b.get("Geometry", {}).get("BoundingBox", {})
            text = " ".join(
                blocks[cid]["Text"]
                for rel in b.get("Relationships", [])
                if rel["Type"] == "CHILD"
                for cid in rel["Ids"]
                if cid in blocks and blocks[cid]["BlockType"] == "WORD"
            )
            cells.append({
                "row": b.get("RowIndex"),
                "col": b.get("ColumnIndex"),
                "text": text,
                "x": geo.get("Left"), "y": geo.get("Top"),
                "width": geo.get("Width"), "height": geo.get("Height"),
                "confidence": b.get("Confidence"),
                "page": b.get("Page"),
            })
    return {"cells": cells, "xlsxUrl": None}
```

### 9.4 Alternativa backend Node.js (Express)

```js
const express = require('express');
const multer = require('multer');
const { TextractClient, AnalyzeDocumentCommand } = require("@aws-sdk/client-textract");

const app = express();
const upload = multer({ limits: { fileSize: 10 * 1024 * 1024 } });
const textract = new TextractClient({ region: process.env.AWS_REGION });

app.post("/api/scan", upload.single("file"), async (req, res) => {
    // validar JWT de req.headers.authorization ...
    const buffer = req.file.buffer;
    const command = new AnalyzeDocumentCommand({
      Document: { Bytes: buffer },
      FeatureTypes: ["TABLES", "FORMS"],
    });
    const { Blocks } = await textract.send(command);
    const byId = Object.fromEntries(Blocks.map(b => [b.Id, b]));
    const cells = Blocks.filter(b => b.BlockType === "CELL").map(b => {
      const geo = b.Geometry?.BoundingBox || {};
      const text = (b.Relationships || [])
        .filter(r => r.Type === "CHILD")
        .flatMap(r => r.Ids)
        .map(id => byId[id]?.Text)
        .join(" ");
      return {
        row: b.RowIndex, col: b.ColumnIndex, text,
        x: geo.Left, y: geo.Top, width: geo.Width, height: geo.Height,
        confidence: b.Confidence, page: b.Page,
      };
    });
    res.json({ cells, xlsxUrl: null });
});

app.listen(process.env.PORT || 8080);
```

---

## 10. Checklist de seguridad

- [ ] API keys de Google Cloud y AWS solo en el backend (variables de entorno o Secret Manager: Google Secret Manager / AWS Secrets Manager).
- [ ] El APK no contiene credenciales de cloud (revisar `build.gradle`, `strings.xml`, `proguard-rules`, assets).
- [ ] Todo el tráfico app→backend y backend→cloud sobre HTTPS/TLS.
- [ ] Backend valida autenticación de la app (JWT o API key propia) antes de llamar a la nube.
- [ ] Principio de mínimo privilegio en IAM (solo `documentai.processors.processOnline` / `textract:DetectDocumentText` y `textract:AnalyzeDocument`).
- [ ] No logging de contenido completo de documentos sensibles; si se loguea, enmascarar y restringir acceso a logs.
- [ ] Rate limiting por usuario en el backend para evitar abusos y costos inesperados.
- [ ] Borrar archivos temporales de imagen del backend tras procesar.

---

## 11. Referencias y fuentes consultadas

Google Document AI:
- Setup y autenticación: https://docs.cloud.google.com/document-ai/docs/setup
- Autenticación API keys (general): https://docs.cloud.google.com/docs/authentication/api-keys
- Application Default Credentials: https://docs.cloud.google.com/docs/authentication/provide-credentials-adc
- Autenticación REST: https://docs.cloud.google.com/docs/authentication/rest
- IAM roles Document AI: https://docs.cloud.google.com/document-ai/docs/access-control/iam-roles
- Referencia REST `process`: https://docs.cloud.google.com/document-ai/docs/reference/rest/v1/projects.locations.processors/process
- ProcessResponse: https://docs.cloud.google.com/document-ai/docs/reference/rest/v1/ProcessResponse
- Documento: https://docs.cloud.google.com/document-ai/docs/reference/rest/v1/Document
- Lista de procesadores: https://docs.cloud.google.com/document-ai/docs/processors-list
- Regiones: https://docs.cloud.google.com/document-ai/docs/regions
- Document OCR: https://docs.cloud.google.com/document-ai/docs/document-ocr
- Form Parser: https://docs.cloud.google.com/document-ai/docs/form-parser
- Precios Document AI: https://cloud.google.com/document-ai/pricing

AWS Textract:
- DetectDocumentText: https://docs.aws.amazon.com/textract/latest/dg/API_DetectDocumentText.html
- AnalyzeDocument: https://docs.aws.amazon.com/textract/latest/dg/API_AnalyzeDocument.html
- Límites/cuotas: https://docs.aws.amazon.com/textract/latest/dg/limits.html
- Precios Textract: https://aws.amazon.com/textract/pricing/
- Calculadora AWS: https://calculator.aws/#/createCalculator/Textract

---

## 12. Recomendación final para EscanerCSV

- Empieza por **AWS Textract `AnalyzeDocument` con `TABLES`** si buscas la respuesta de celdas más directa (`RowIndex/ColumnIndex` + geometría por celda) y ya estás familiarizado con AWS.
- Usa **Google Document AI Layout Parser** si necesitas mejor comprensión de diseño de página, listas y tablas en documentos variados, o **Form Parser** si además de tablas necesitas campos clave-valor y casillas.
- Implementa el backend intermedio desde el día 1: es la única forma de cumplir con el requisito de no exponer API keys en el APK y de tener un contrato de respuesta unificado independiente del proveedor de OCR.