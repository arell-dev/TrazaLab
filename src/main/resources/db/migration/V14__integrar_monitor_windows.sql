CREATE TABLE monitor_aprovisionamiento (
    computadora_id INTEGER PRIMARY KEY REFERENCES computadora (computadora_id),
    creador_id INTEGER NOT NULL REFERENCES usuario (usuario_id),
    codigo_hash CHAR(64) NOT NULL UNIQUE,
    vence TIMESTAMPTZ NOT NULL
);

CREATE TABLE monitor_instalacion (
    instalacion_id UUID PRIMARY KEY,
    computadora_id INTEGER NOT NULL REFERENCES computadora (computadora_id),
    token_hash CHAR(64) NOT NULL UNIQUE,
    creada TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    revocada TIMESTAMPTZ
);

CREATE UNIQUE INDEX uq_monitor_instalacion_vigente
    ON monitor_instalacion (computadora_id) WHERE revocada IS NULL;

CREATE TABLE monitor_codigo_cli (
    usuario_id INTEGER PRIMARY KEY REFERENCES usuario (usuario_id) ON DELETE CASCADE,
    version_seguridad BIGINT NOT NULL,
    codigo_hash CHAR(64) NOT NULL UNIQUE,
    vence TIMESTAMPTZ NOT NULL
);

CREATE TABLE monitor_sesion_cli (
    sesion_id UUID PRIMARY KEY,
    instalacion_id UUID NOT NULL REFERENCES monitor_instalacion (instalacion_id),
    usuario_id INTEGER NOT NULL REFERENCES usuario (usuario_id) ON DELETE CASCADE,
    version_seguridad BIGINT NOT NULL,
    acceso_hash CHAR(64) NOT NULL UNIQUE,
    renovacion_hash CHAR(64) NOT NULL UNIQUE,
    revocacion_hash CHAR(64) NOT NULL UNIQUE,
    acceso_vence TIMESTAMPTZ NOT NULL,
    ultimo_acceso TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    revocada TIMESTAMPTZ
);

CREATE INDEX ix_monitor_sesion_cli_usuario
    ON monitor_sesion_cli (usuario_id, ultimo_acceso DESC) WHERE revocada IS NULL;

CREATE TABLE monitor_renovacion_usada (
    renovacion_hash CHAR(64) PRIMARY KEY,
    sesion_id UUID NOT NULL REFERENCES monitor_sesion_cli (sesion_id) ON DELETE CASCADE,
    usada TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp()
);

CREATE INDEX ix_monitor_renovacion_usada_fecha ON monitor_renovacion_usada (usada);

CREATE TABLE monitor_estado_equipo (
    computadora_id INTEGER PRIMARY KEY REFERENCES computadora (computadora_id),
    ultima_comunicacion TIMESTAMPTZ,
    conectividad VARCHAR(20) NOT NULL DEFAULT 'DESCONOCIDA',
    energia VARCHAR(20) NOT NULL DEFAULT 'DESCONOCIDA',
    energia_observada TIMESTAMPTZ,
    inventario JSONB,
    inventario_observado TIMESTAMPTZ,
    serie_detectada VARCHAR(120),

    CONSTRAINT ck_monitor_conectividad CHECK (conectividad IN ('EN_LINEA', 'SIN_COMUNICACION', 'DESCONOCIDA')),
    CONSTRAINT ck_monitor_energia CHECK (energia IN ('ENCENDIDA', 'APAGADO_NOTIFICADO', 'DESCONOCIDA'))
);

CREATE INDEX ix_monitor_estado_plazo
    ON monitor_estado_equipo (ultima_comunicacion) WHERE conectividad = 'EN_LINEA';

CREATE TABLE monitor_evento (
    instalacion_id UUID NOT NULL REFERENCES monitor_instalacion (instalacion_id),
    evento_id UUID NOT NULL,
    computadora_id INTEGER NOT NULL REFERENCES computadora (computadora_id),
    tipo VARCHAR(24) NOT NULL,
    fuente VARCHAR(100) NOT NULL,
    observado_utc TIMESTAMPTZ NOT NULL,
    recibido_utc TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    datos JSONB NOT NULL,

    PRIMARY KEY (instalacion_id, evento_id),
    CONSTRAINT ck_monitor_evento_tipo CHECK (tipo IN ('INVENTARIO', 'PNP_CONECTADO', 'PNP_DESCONECTADO', 'WINDOWS', 'INICIO', 'APAGADO'))
);

CREATE INDEX ix_monitor_evento_equipo_fecha
    ON monitor_evento (computadora_id, observado_utc DESC, recibido_utc DESC, evento_id);

CREATE TABLE monitor_modo_mantenimiento (
    modo_id UUID PRIMARY KEY,
    computadora_id INTEGER NOT NULL REFERENCES computadora (computadora_id),
    inicio TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    inicio_usuario_id INTEGER NOT NULL REFERENCES usuario (usuario_id),
    fin TIMESTAMPTZ,
    fin_usuario_id INTEGER REFERENCES usuario (usuario_id),

    CONSTRAINT ck_monitor_modo_fin CHECK ((fin IS NULL) = (fin_usuario_id IS NULL))
);

CREATE UNIQUE INDEX uq_monitor_modo_activo
    ON monitor_modo_mantenimiento (computadora_id) WHERE fin IS NULL;
