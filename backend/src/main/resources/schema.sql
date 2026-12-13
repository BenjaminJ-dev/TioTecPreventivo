-- Legado global sin propietario verificable. La API /me nunca consulta estas marcas.
CREATE TABLE IF NOT EXISTS acciones_preventivas (
    id INTEGER PRIMARY KEY,
    completada BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS preguntas (
    id INTEGER PRIMARY KEY,
    texto VARCHAR(512) NOT NULL,
    orden INTEGER NOT NULL UNIQUE
);

-- Legado anónimo: perfil_id corresponde a la instalación, no a una cuenta.
CREATE TABLE IF NOT EXISTS respuestas_evaluacion (
    perfil_id UUID NOT NULL,
    pregunta_id INTEGER NOT NULL REFERENCES preguntas (id),
    respuesta BOOLEAN NOT NULL,
    PRIMARY KEY (perfil_id, pregunta_id)
);

CREATE TABLE IF NOT EXISTS respuestas_usuario (
    usuario_id UUID NOT NULL,
    pregunta_id INTEGER NOT NULL REFERENCES preguntas (id),
    respuesta BOOLEAN NOT NULL,
    PRIMARY KEY (usuario_id, pregunta_id)
);

CREATE TABLE IF NOT EXISTS acciones_usuario (
    usuario_id UUID NOT NULL,
    id INTEGER NOT NULL CHECK (id >= 0),
    completada BOOLEAN NOT NULL,
    PRIMARY KEY (usuario_id, id)
);

-- El antiguo CHECK tenía un nombre automático de H2. Quitar solo ese límite.
EXECUTE IMMEDIATE COALESCE((
    SELECT 'ALTER TABLE acciones_usuario DROP CONSTRAINT ' || t.constraint_name
    FROM information_schema.table_constraints t
    JOIN information_schema.check_constraints c USING (constraint_schema, constraint_name)
    WHERE t.table_schema = CURRENT_SCHEMA AND t.table_name = 'ACCIONES_USUARIO'
      AND c.check_clause = '"ID" BETWEEN 0 AND 3'
), 'SET @catalogo_actual = 1');

ALTER TABLE preguntas ADD COLUMN IF NOT EXISTS activa BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE preguntas ADD COLUMN IF NOT EXISTS anterior INT REFERENCES preguntas(id);
ALTER TABLE preguntas ADD COLUMN IF NOT EXISTS posicion INT;
CREATE SEQUENCE IF NOT EXISTS nueva_pregunta START WITH 5;
CREATE SEQUENCE IF NOT EXISTS nueva_recomendacion START WITH 4;

CREATE TABLE IF NOT EXISTS recomendaciones (
    id INT PRIMARY KEY,
    pregunta_id INT NOT NULL REFERENCES preguntas(id),
    texto VARCHAR(512) NOT NULL,
    activa BOOLEAN DEFAULT TRUE NOT NULL,
    anterior INT REFERENCES recomendaciones(id),
    pregunta_activa INT GENERATED ALWAYS AS (CASE WHEN activa THEN pregunta_id END) UNIQUE
);
