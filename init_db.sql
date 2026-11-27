CREATE DATABASE IF NOT EXISTS escaner_csv CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'escaner'@'%' IDENTIFIED BY 'Vivatuputamadre4532.';

GRANT ALL PRIVILEGES ON escaner_csv.* TO 'escaner'@'%';
FLUSH PRIVILEGES;

USE escaner_csv;

CREATE TABLE IF NOT EXISTS usuarios (
    android_id VARCHAR(128) NOT NULL,
    creditos INT NOT NULL DEFAULT 0,
    activo TINYINT(1) NOT NULL DEFAULT 0,
    fecha_activacion DATETIME NULL,
    creado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actualizado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (android_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS transacciones (
    id INT AUTO_INCREMENT NOT NULL,
    android_id VARCHAR(128) NOT NULL,
    tipo ENUM('compra', 'descuento', 'activacion') NOT NULL,
    monto INT NOT NULL,
    saldo_des INT NOT NULL,
    saldo_hasta INT NOT NULL,
    creado_en DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_android (android_id),
    INDEX idx_tipo (tipo),
    INDEX idx_creado (creado_en)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
