import os
import hashlib
import hmac
import time
from typing import Optional

from fastapi import FastAPI, HTTPException, Depends, status, UploadFile, File
from fastapi.security import HTTPBearer, HTTPAuthorizationCredentials
from pydantic import BaseModel
from dotenv import load_dotenv
import mysql.connector
from mysql.connector import pooling, Error

load_dotenv()

app = FastAPI(title="EscanerCSV Credito Server", version="1.0.0")

# ---------------------------------------------------------------------------
# Configuración desde variables de entorno
# ---------------------------------------------------------------------------
DB_CONFIG = {
    "host": os.getenv("DB_HOST", "localhost"),
    "port": int(os.getenv("DB_PORT", "3306")),
    "user": os.getenv("DB_USER", "escaner"),
    "password": os.getenv("DB_PASSWORD", ""),
    "database": os.getenv("DB_NAME", "escaner_csv"),
    "autocommit": False,
}

API_KEY = os.getenv("API_KEY", "cambiar-api-key-en-produccion")
ACTIVATION_SECRET = os.getenv("ACTIVATION_SECRET", "cambiar-esta-clave-en-produccion")

# ---------------------------------------------------------------------------
# Pool de conexiones MySQL
# ---------------------------------------------------------------------------
cnx_pool: Optional[pooling.MySQLConnectionPool] = None


def init_pool():
    global cnx_pool
    cnx_pool = pooling.MySQLConnectionPool(
        pool_name="escaner_pool",
        pool_size=5,
        **DB_CONFIG,
    )


def get_conn():
    if cnx_pool is None:
        init_pool()
    return cnx_pool.get_connection()


# ---------------------------------------------------------------------------
# Inicialización del esquema al arrancar
# ---------------------------------------------------------------------------
@app.on_event("startup")
def startup():
    init_pool()
    conn = get_conn()
    try:
        with conn.cursor() as cur:
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS usuarios (
                    android_id VARCHAR(128) PRIMARY KEY,
                    creditos INT NOT NULL DEFAULT 0,
                    activo TINYINT(1) NOT NULL DEFAULT 0,
                    fecha_activacion DATETIME NULL,
                    creado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    actualizado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """
            )
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS transacciones (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    android_id VARCHAR(128) NOT NULL,
                    tipo ENUM('compra', 'descuento', 'activacion') NOT NULL,
                    monto INT NOT NULL,
                    saldo_des INT NOT NULL,
                    saldo_hasta INT NOT NULL,
                    creado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    INDEX idx_android (android_id),
                    INDEX idx_tipo (tipo),
                    INDEX idx_creado (creado_en)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """
            )
        conn.commit()
    except Error as e:
        # Si falla la creación de tablas seguimos arrancando; los endpoints
        # devolverán error claro al consultar.
        print(f"Aviso: no se pudo inicializar el esquema: {e}")
    finally:
        conn.close()


# ---------------------------------------------------------------------------
# Dependencia de autenticación (API Key compartida app ↔ servidor)
# ---------------------------------------------------------------------------
security = HTTPBearer()


def verificar_api_key(
    credentials: HTTPAuthorizationCredentials = Depends(security),
) -> str:
    if credentials.scheme.lower() != "bearer" or not hmac.compare_digest(
        credentials.credentials, API_KEY
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED, detail="API key inválida"
        )
    return credentials.credentials


# ---------------------------------------------------------------------------
# Modelos de solicitud/respuesta
# ---------------------------------------------------------------------------
class SaldoRequest(BaseModel):
    android_id: str


class SaldoResponse(BaseModel):
    android_id: str
    creditos: int
    activo: bool


class DescontarRequest(BaseModel):
    android_id: str


class DescontarResponse(BaseModel):
    ok: bool
    creditos_restantes: int
    mensaje: str


class ActivarRequest(BaseModel):
    android_id: str
    codigo: str
    firma: str


class ActivarResponse(BaseModel):
    ok: bool
    creditos: int
    mensaje: str


# ---------------------------------------------------------------------------
# Utilidades
# ---------------------------------------------------------------------------
def firma_valida(codigo: str, firma: str) -> bool:
    """Verifica la firma HMAC-SHA256 del código de activación."""
    esperado = hmac.new(
        ACTIVATION_SECRET.encode("utf-8"), codigo.encode("utf-8"), hashlib.sha256
    ).hexdigest()
    return hmac.compare_digest(esperado, firma)


def registrar_transaccion(
    cur, android_id: str, tipo: str, monto: int, saldo_des: int, saldo_hasta: int
):
    cur.execute(
        """
        INSERT INTO transacciones
            (android_id, tipo, monto, saldo_des, saldo_hasta)
        VALUES (%s, %s, %s, %s, %s)
        """,
        (android_id, tipo, monto, saldo_des, saldo_hasta),
    )


# ---------------------------------------------------------------------------
# Endpoints
# ---------------------------------------------------------------------------
@app.get("/api/health")
def health():
    return {"status": "ok"}


@app.post("/api/creditos/saldo", response_model=SaldoResponse)
def consultar_saldo(
    req: SaldoRequest, _key: str = Depends(verificar_api_key)
) -> SaldoResponse:
    conn = get_conn()
    try:
        with conn.cursor(dictionary=True) as cur:
            cur.execute(
                "SELECT android_id, creditos, activo FROM usuarios WHERE android_id = %s",
                (req.android_id,),
            )
            row = cur.fetchone()
            if not row:
                # Dispositivo visto por primera vez: se crea con 0 créditos.
                cur.execute(
                    "INSERT INTO usuarios (android_id, creditos, activo) VALUES (%s, 0, 0)",
                    (req.android_id,),
                )
                conn.commit()
                return SaldoResponse(android_id=req.android_id, creditos=0, activo=False)
            return SaldoResponse(
                android_id=row["android_id"],
                creditos=int(row["creditos"]),
                activo=bool(row["activo"]),
            )
    finally:
        conn.close()


@app.post("/api/creditos/descontar", response_model=DescontarResponse)
def descontar_credito(
    req: DescontarRequest, _key: str = Depends(verificar_api_key)
) -> DescontarResponse:
    """Descuenta 1 crédito de forma atómica. Bloquea la fila con FOR UPDATE."""
    conn = get_conn()
    try:
        with conn.cursor(dictionary=True, buffered=True) as cur:
            # Bloqueo pesimista: evita que dos peticiones concurrentes descuenten
            # el mismo crédito cuando el saldo es 1.
            cur.execute(
                "SELECT creditos, activo FROM usuarios WHERE android_id = %s FOR UPDATE",
                (req.android_id,),
            )
            row = cur.fetchone()
            if not row:
                cur.execute(
                    "INSERT INTO usuarios (android_id, creditos, activo) VALUES (%s, 0, 0)",
                    (req.android_id,),
                )
                conn.commit()
                return DescontarResponse(
                    ok=False,
                    creditos_restantes=0,
                    mensaje="Sin créditos disponibles",
                )

            creditos = int(row["creditos"])
            if creditos <= 0:
                return DescontarResponse(
                    ok=False,
                    creditos_restantes=0,
                    mensaje="Sin créditos disponibles",
                )

            nuevo_saldo = creditos - 1
            cur.execute(
                "UPDATE usuarios SET creditos = %s WHERE android_id = %s",
                (nuevo_saldo, req.android_id),
            )
            registrar_transaccion(
                cur, req.android_id, "descuento", 1, creditos, nuevo_saldo
            )
            conn.commit()
            return DescontarResponse(
                ok=True,
                creditos_restantes=nuevo_saldo,
                mensaje="Crédito descontado correctamente",
            )
    finally:
        conn.close()


@app.post("/api/creditos/activar", response_model=ActivarResponse)
def activar_creditos(
    req: ActivarRequest, _key: str = Depends(verificar_api_key)
) -> ActivarResponse:
    """Activa créditos tras comprobante de PayPal.

    El código de activación lo genera el dueño y tiene el formato:
        <creditos>|<android_id>|<timestamp_unix>|<secuencia>
    y va acompañado de su firma HMAC-SHA256 con ACTIVATION_SECRET.
    """
    if not firma_valida(req.codigo, req.firma):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Firma de activación inválida",
        )

    partes = req.codigo.split("|")
    if len(partes) != 4:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Código de activación mal formado",
        )

    creditos_str, android_id_codigo, timestamp_str, _secuencia = partes
    try:
        creditos = int(creditos_str)
        timestamp = int(timestamp_str)
    except ValueError:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Código de activación inválido",
        )

    if creditos <= 0:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Cantidad de créditos inválida",
        )

    # El código debe corresponder al dispositivo que lo canjea.
    if android_id_codigo != req.android_id:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="El código no corresponde a este dispositivo",
        )

    # Expiración: 7 días desde la generación del código.
    ahora = int(time.time())
    if ahora - timestamp > 7 * 24 * 3600:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="El código de activación ha expirado",
        )

    conn = get_conn()
    try:
        with conn.cursor(dictionary=True, buffered=True) as cur:
            cur.execute(
                "SELECT creditos, activo FROM usuarios WHERE android_id = %s FOR UPDATE",
                (req.android_id,),
            )
            row = cur.fetchone()
            saldo_antes = int(row["creditos"]) if row else 0
            nuevos = saldo_antes + creditos

            if not row:
                cur.execute(
                    "INSERT INTO usuarios (android_id, creditos, activo) VALUES (%s, %s, 1)",
                    (req.android_id, nuevos),
                )
            else:
                cur.execute(
                    "UPDATE usuarios SET creditos = %s, activo = 1, fecha_activacion = NOW() WHERE android_id = %s",
                    (nuevos, req.android_id),
                )
            registrar_transaccion(
                cur, req.android_id, "activacion", creditos, saldo_antes, nuevos
            )
            conn.commit()
            return ActivarResponse(
                ok=True,
                creditos=nuevos,
                mensaje=f"Se activaron {creditos} créditos (total: {nuevos})",
            )
    finally:
        conn.close()


# ---------------------------------------------------------------------------
# Escaneo de documentos con Google Document AI (Layout Parser)
# ---------------------------------------------------------------------------

GOOGLE_CLOUD_PROJECT = os.getenv("GOOGLE_CLOUD_PROJECT", "")
GOOGLE_CLOUD_LOCATION = os.getenv("GOOGLE_CLOUD_LOCATION", "us")
GOOGLE_DOCUMENT_AI_PROCESSOR_ID = os.getenv("GOOGLE_DOCUMENT_AI_PROCESSOR_ID", "")

try:
    from google.cloud import documentai_v1 as documentai
    DOCUMENT_AI_DISPONIBLE = True
except Exception:  # pragma: no cover - solo falla si no esta instalado el SDK
    DOCUMENT_AI_DISPONIBLE = False


class Cell(BaseModel):
    fila: int
    columna: int
    texto: str
    x: float
    y: float
    ancho: float
    alto: float
    confianza: float
    pagina: int = 1


class ScanResponse(BaseModel):
    celdas: list[Cell]
    paginas: int
    proveedor: str = "google-document-ai"


def _texto_de_anchor(anchor, texto_documento: str) -> str:
    if not anchor:
        return ""
    contenido = getattr(anchor, "content", None)
    if contenido:
        return contenido
    segmentos = getattr(anchor, "text_segments", None) or []
    partes = []
    for segmento in segmentos:
        inicio = int(getattr(segmento, "start_index", 0) or 0)
        fin = int(getattr(segmento, "end_index", len(texto_documento)) or len(texto_documento))
        partes.append(texto_documento[inicio:fin])
    return "".join(partes)


def _normalizar_celdas(documento) -> list[Cell]:
    celdas: list[Cell] = []
    texto_documento = getattr(documento, "text", "") or ""
    for pagina in documento.pages:
        numero_pagina = getattr(pagina, "page_number", 1) or 1
        for indice_fila, fila in enumerate(pagina.tables):
            for indice_columna, celda in enumerate(fila.cells):
                diseno = celda.layout
                vertices = [v for v in (diseno.bounding_box.normalized_vertices if diseno and diseno.bounding_box else [])]
                xs = [v.x for v in vertices]
                ys = [v.y for v in vertices]
                celdas.append(Cell(
                    fila=indice_fila,
                    columna=indice_columna,
                    texto=_texto_de_anchor(getattr(diseno, "text_anchor", None), texto_documento),
                    x=min(xs) if xs else 0.0,
                    y=min(ys) if ys else 0.0,
                    ancho=(max(xs) - min(xs)) if xs else 0.0,
                    alto=(max(ys) - min(ys)) if ys else 0.0,
                    confianza=float(getattr(celda, "confidence", 0.0) or 0.0),
                    pagina=numero_pagina,
                ))
    return celdas


@app.post("/api/scan", response_model=ScanResponse)
async def escanear_documento(
    file: UploadFile = File(...),
    _key: str = Depends(verificar_api_key),
) -> ScanResponse:
    """Envia una imagen a Google Document AI y devuelve las celdas detectadas.

    Requiere en el entorno del servidor:
      GOOGLE_CLOUD_PROJECT, GOOGLE_CLOUD_LOCATION, GOOGLE_DOCUMENT_AI_PROCESSOR_ID
      y GOOGLE_APPLICATION_CREDENTIALS (ruta a la cuenta de servicio).
    """
    if not GOOGLE_CLOUD_PROJECT or not GOOGLE_DOCUMENT_AI_PROCESSOR_ID:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Document AI no configurado: define GOOGLE_CLOUD_PROJECT y GOOGLE_DOCUMENT_AI_PROCESSOR_ID",
        )
    if not DOCUMENT_AI_DISPONIBLE:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="SDK de Google Document AI no instalado (google-cloud-documentai)",
        )
    contenido = await file.read()
    if len(contenido) > 10 * 1024 * 1024:
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail="Documento demasiado grande (maximo 10 MB)",
        )
    tipo_mime = file.content_type or "image/jpeg"
    try:
        cliente = documentai.DocumentProcessorServiceClient()
        nombre = (
            f"projects/{GOOGLE_CLOUD_PROJECT}/locations/{GOOGLE_CLOUD_LOCATION}"
            f"/processors/{GOOGLE_DOCUMENT_AI_PROCESSOR_ID}"
        )
        documento_raw = documentai.RawDocument(content=contenido, mime_type=tipo_mime)
        solicitud = documentai.ProcessRequest(name=nombre, raw_document=documento_raw)
        resultado = cliente.process_document(request=solicitud)
        documento = resultado.document
    except Exception as error:  # pragma: no cover - depende de la nube
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail=f"Error de Google Document AI: {error}",
        )
    celdas = _normalizar_celdas(documento)
    return ScanResponse(
        celdas=celdas,
        paginas=len(documento.pages),
        proveedor="google-document-ai",
    )
