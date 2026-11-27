# Servidor de validación de créditos — EscanerCSV

Backend ligero que se ejecuta en tu laptop (Linux + MySQL) y sirve de **fuente de verdad** para los créditos de escaneo en la nube. La app Android consulta `/api/creditos/saldo` y `/api/creditos/descontar` antes de exportar con Google Document AI o AWS Textract.

## Endpoints

| Método | Ruta | Descripción |
|--------|------|-------------|
| POST | `/api/creditos/saldo` | Devuelve créditos disponibles y estado de activación de un dispositivo (`android_id`). |
| POST | `/api/creditos/descontar` | Descuenta 1 crédito atómicamente (bloqueo `FOR UPDATE`) si hay saldo. |
| POST | `/api/creditos/activar` | Activa créditos tras comprobante de PayPal, validando una firma HMAC del dueño. |
| GET | `/api/health` | Health check. |

## Requisitos

- Python 3.9+
- MySQL o MariaDB (en la laptop)
- pip

## Instalación en la laptop

```bash
# 1. Crear y activar entorno virtual
python3 -m venv venv
source venv/bin/activate

# 2. Instalar dependencias
pip install -r requirements.txt

# 3. Copiar variables de entorno y ajustarlas
cp .env.example .env
# Editar .env con host, usuario, contraseña y base de datos de MySQL

# 4. Iniciar MySQL y crear la base de datos (opcional: el schema se crea solo al arrancar)
# Ejemplo con MariaDB/MySQL local:
# sudo systemctl start mariadb
# mysql -u root -p -e "CREATE DATABASE escaner_csv CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"

# 5. Ejecutar el servidor
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

El servidor escucha en `0.0.0.0:8000`. Desde el teléfono Android (misma WiFi) la base URL será `http://<IP-de-tu-laptop>:8000` para pruebas, o `https://<dominio>:8000` con un reverse proxy y certificado para producción.

## Seguridad

- Las credenciales de MySQL y la clave secreta de firma de códigos de activación viven en `.env` (nunca en el APK).
- Cada endpoint exige una `API_KEY` enviada por la app en el encabezado `Authorization: Bearer <api_key>`.
- El descontar es atómico: transacción con `FOR UPDATE` para evitar carreras y saldos negativos.
- Se registra cada transacción (compra/descuento/activación) con saldos antes y después para auditoría.

> Recordatorio: este servidor valida los créditos, pero el pago ocurre fuera de la app en https://paypal.me/RE0nline. El dueño genera el código de activación (firmado con `ACTIVATION_SECRET`) y se lo entrega al usuario para canjearlo en la app.
