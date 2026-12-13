CREATE TABLE IF NOT EXISTS roles (
    id INTEGER PRIMARY KEY,
    nombre VARCHAR(32) NOT NULL UNIQUE,
    descripcion VARCHAR(255) NOT NULL
);

CREATE TABLE IF NOT EXISTS usuarios (
    id UUID PRIMARY KEY,
    nombre VARCHAR(100) NOT NULL,
    apellido VARCHAR(100) NOT NULL,
    correo VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(60) NOT NULL,
    rol_id INTEGER NOT NULL REFERENCES roles(id)
);

ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS version_sesion BIGINT DEFAULT 0 NOT NULL;
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS recuperacion_hash VARBINARY(32);
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS recuperacion_expira TIMESTAMP WITH TIME ZONE;
CREATE UNIQUE INDEX IF NOT EXISTS idx_recuperacion_hash ON usuarios(recuperacion_hash);

ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS activo BOOLEAN DEFAULT TRUE NOT NULL;

CREATE TABLE IF NOT EXISTS asignaciones (
    id UUID PRIMARY KEY,
    supervisor_id UUID NOT NULL REFERENCES usuarios(id),
    usuario_id UUID NOT NULL REFERENCES usuarios(id),
    asignado_por UUID NOT NULL REFERENCES usuarios(id),
    fecha_asignacion TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    activa BOOLEAN NOT NULL DEFAULT TRUE,
    fecha_revocacion TIMESTAMP WITH TIME ZONE,
    -- Las filas retiradas quedan fuera de la unicidad del par activo.
    usuario_activo UUID GENERATED ALWAYS AS (CASE WHEN activa THEN usuario_id END),
    UNIQUE (supervisor_id, usuario_activo),
    CHECK (supervisor_id <> usuario_id),
    CHECK (activa = (fecha_revocacion IS NULL))
);
