ALTER TABLE monitor_codigo_estado
    DROP CONSTRAINT ck_monitor_codigo_estado_tipo,
    DROP CONSTRAINT ck_monitor_codigo_estado_equipo,
    ADD COLUMN ubicacion_id INTEGER REFERENCES ubicacion (ubicacion_id) ON DELETE RESTRICT;

ALTER TABLE monitor_codigo_estado
    ADD CONSTRAINT ck_monitor_codigo_estado_tipo CHECK (tipo IN ('CONSOLA', 'INSTALACION', 'ALTA')),
    ADD CONSTRAINT ck_monitor_codigo_estado_equipo CHECK (
        (tipo = 'CONSOLA' AND computadora_id IS NULL AND ubicacion_id IS NULL)
        OR (tipo = 'INSTALACION' AND computadora_id IS NOT NULL AND ubicacion_id IS NULL)
        OR (tipo = 'ALTA' AND computadora_id IS NULL AND ubicacion_id IS NOT NULL)
    );

CREATE TABLE monitor_alta_equipo (
    emision_id UUID PRIMARY KEY REFERENCES monitor_codigo_estado (emision_id) ON DELETE CASCADE,
    ubicacion_id INTEGER NOT NULL REFERENCES ubicacion (ubicacion_id) ON DELETE RESTRICT,
    codigo_hash CHAR(64) NOT NULL UNIQUE,
    vence TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_monitor_alta_equipo_vence ON monitor_alta_equipo (vence);
