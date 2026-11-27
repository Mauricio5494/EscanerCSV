-- Esquema de base de datos para el servidor de créditos de EscanerCSV.
-- Se crea automáticamente al arrancar la app (endpoint startup),
-- pero se puede aplicar manualmente con:
--   mysql -u <usuario> -p <base_datos> < schema.sql

CREATE TABLE IF NOT EXISTS usuarios (
    android_id VARCHAR(128) PRIMARY KEY,
    creditos INT NOT NULL DEFAULT 0,
    activo TINYINT(1) NOT NULL DEFAULT 0,
    fecha_activacion DATETIME NULL,
    creado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actualizado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
