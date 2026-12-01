CREATE TABLE monitor_codigo_equipo (
    id SMALLINT NOT NULL,
    siguiente BIGINT NOT NULL,
    CONSTRAINT pk_monitor_codigo_equipo PRIMARY KEY (id),
    CONSTRAINT ck_monitor_codigo_equipo_unico CHECK (id = 1),
    CONSTRAINT ck_monitor_codigo_equipo_siguiente CHECK (siguiente > 0)
);

INSERT INTO monitor_codigo_equipo (id, siguiente)
SELECT 1,
       COALESCE(MAX(SUBSTRING(codigo_qr FROM '^PC-([0-9]+)$')::BIGINT), 0) + 1
FROM computadora;
