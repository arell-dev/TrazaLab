ALTER TABLE monitor_codigo_cli
    ADD COLUMN emision_id UUID NOT NULL DEFAULT gen_random_uuid();

ALTER TABLE monitor_aprovisionamiento
    ADD COLUMN emision_id UUID NOT NULL DEFAULT gen_random_uuid();

CREATE TABLE monitor_codigo_estado (
    emision_id UUID PRIMARY KEY,
    tipo VARCHAR(16) NOT NULL,
    usuario_id INTEGER NOT NULL REFERENCES usuario (usuario_id) ON DELETE CASCADE,
    computadora_id INTEGER REFERENCES computadora (computadora_id) ON DELETE CASCADE,
    codigo_hash CHAR(64) NOT NULL UNIQUE,
    vence TIMESTAMPTZ NOT NULL,
    estado VARCHAR(16) NOT NULL DEFAULT 'ACTIVO',
    creado TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    actualizado TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    CONSTRAINT ck_monitor_codigo_estado_tipo CHECK (tipo IN ('CONSOLA', 'INSTALACION')),
    CONSTRAINT ck_monitor_codigo_estado_valor CHECK (estado IN ('ACTIVO', 'USADO', 'REEMPLAZADO', 'REVOCADO')),
    CONSTRAINT ck_monitor_codigo_estado_equipo CHECK (
        (tipo = 'CONSOLA' AND computadora_id IS NULL)
        OR (tipo = 'INSTALACION' AND computadora_id IS NOT NULL)
    )
);

CREATE INDEX ix_monitor_codigo_estado_usuario ON monitor_codigo_estado (usuario_id, vence);
CREATE INDEX ix_monitor_codigo_estado_computadora ON monitor_codigo_estado (computadora_id, vence);

INSERT INTO monitor_codigo_estado (emision_id, tipo, usuario_id, codigo_hash, vence)
SELECT emision_id, 'CONSOLA', usuario_id, codigo_hash, vence
FROM monitor_codigo_cli;

INSERT INTO monitor_codigo_estado (emision_id, tipo, usuario_id, computadora_id, codigo_hash, vence)
SELECT a.emision_id, 'INSTALACION', a.creador_id, a.computadora_id, a.codigo_hash, a.vence
FROM monitor_aprovisionamiento a;
