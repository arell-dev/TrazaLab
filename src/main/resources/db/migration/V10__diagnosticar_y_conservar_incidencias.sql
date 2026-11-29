ALTER TABLE incidencia
    ADD COLUMN causa VARCHAR(25) NOT NULL DEFAULT 'POR_DETERMINAR',
    ADD COLUMN resultado_diagnostico VARCHAR(25) NOT NULL DEFAULT 'EN_REVISION',
    ADD COLUMN evidencia_diagnostico TEXT,
    ADD COLUMN accion_diagnostico TEXT,
    ADD COLUMN fecha_diagnostico TIMESTAMP WITH TIME ZONE,
    ADD COLUMN diagnosticada_por_id INTEGER REFERENCES usuario (usuario_id),
    ADD COLUMN motivo_archivo TEXT,
    ADD COLUMN fecha_archivo TIMESTAMP WITH TIME ZONE,
    ADD COLUMN archivada_por_id INTEGER REFERENCES usuario (usuario_id),
    ADD CONSTRAINT ck_incidencia_causa CHECK (causa IN (
        'ACCION_HUMANA', 'FALTA_MANTENIMIENTO', 'SISTEMA_CONFIGURACION', 'COMPONENTE', 'POR_DETERMINAR'
    )),
    ADD CONSTRAINT ck_incidencia_resultado_diagnostico CHECK (resultado_diagnostico IN (
        'EN_REVISION', 'SIN_FALLA_COMPROBADA', 'FALLA_CONFIRMADA'
    )),
    ADD CONSTRAINT ck_incidencia_diagnostico_auditable CHECK (
        (fecha_diagnostico IS NULL AND diagnosticada_por_id IS NULL AND evidencia_diagnostico IS NULL
            AND accion_diagnostico IS NULL AND resultado_diagnostico = 'EN_REVISION' AND causa = 'POR_DETERMINAR')
        OR (fecha_diagnostico IS NOT NULL AND diagnosticada_por_id IS NOT NULL AND evidencia_diagnostico IS NOT NULL
            AND btrim(evidencia_diagnostico) <> '' AND (resultado_diagnostico <> 'SIN_FALLA_COMPROBADA'
                OR (accion_diagnostico IS NOT NULL AND btrim(accion_diagnostico) <> '')))
    ),
    ADD CONSTRAINT ck_incidencia_archivo_auditable CHECK (
        (fecha_archivo IS NULL AND archivada_por_id IS NULL AND motivo_archivo IS NULL)
        OR (fecha_archivo IS NOT NULL AND archivada_por_id IS NOT NULL AND motivo_archivo IS NOT NULL
            AND btrim(motivo_archivo) <> '' AND estado = 'cerrada')
    );

ALTER TABLE falla
    ADD COLUMN estado_verificacion VARCHAR(15) NOT NULL DEFAULT 'POR_VERIFICAR',
    ADD COLUMN evidencia_verificacion TEXT,
    ADD COLUMN fecha_verificacion TIMESTAMP WITH TIME ZONE,
    ADD COLUMN verificada_por_id INTEGER REFERENCES usuario (usuario_id),
    ADD CONSTRAINT ck_falla_verificacion_auditable CHECK (
        (estado_verificacion = 'POR_VERIFICAR' AND evidencia_verificacion IS NULL
            AND fecha_verificacion IS NULL AND verificada_por_id IS NULL)
        OR (estado_verificacion IN ('CONFIRMADA', 'DESCARTADA') AND evidencia_verificacion IS NOT NULL
            AND btrim(evidencia_verificacion) <> '' AND fecha_verificacion IS NOT NULL AND verificada_por_id IS NOT NULL)
    );

ALTER TABLE mantenimiento
    ADD COLUMN incidencia_id INTEGER REFERENCES incidencia (incidencia_id);

UPDATE mantenimiento
SET incidencia_id = falla.incidencia_id
FROM falla
WHERE mantenimiento.falla_id = falla.falla_id;

CREATE INDEX idx_mantenimiento_incidencia ON mantenimiento (incidencia_id);

CREATE OR REPLACE FUNCTION fn_validar_mantenimiento()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    estado_usuario VARCHAR(15);
    rol_usuario VARCHAR(60);
    incidencia_falla INTEGER;
    estado_falla VARCHAR(15);
    computadora_incidencia INTEGER;
    incidencia_archivada BOOLEAN;
BEGIN
    SELECT usuario.estado, rol.nombre
    INTO estado_usuario, rol_usuario
    FROM usuario
    JOIN rol ON rol.rol_id = usuario.rol_id
    WHERE usuario.usuario_id = NEW.usuario_id;

    IF estado_usuario IS DISTINCT FROM 'activo'
        OR rol_usuario NOT IN ('Administrador', 'Técnico de Soporte', 'Técnico de Laboratorio') THEN
        RAISE EXCEPTION 'La cuenta % no está activa o no tiene permiso para registrar mantenimiento.', NEW.usuario_id;
    END IF;

    IF NEW.tipo = 'correctivo' AND NEW.falla_id IS NULL THEN
        RAISE EXCEPTION 'Un mantenimiento correctivo debe estar asociado a una falla confirmada.';
    END IF;

    IF NEW.falla_id IS NOT NULL THEN
        SELECT falla.incidencia_id, falla.estado_verificacion
        INTO incidencia_falla, estado_falla
        FROM falla
        WHERE falla.falla_id = NEW.falla_id;

        IF estado_falla IS DISTINCT FROM 'CONFIRMADA' THEN
            RAISE EXCEPTION 'La falla % debe estar confirmada para registrarle mantenimiento.', NEW.falla_id;
        END IF;

        IF NEW.incidencia_id IS NOT NULL AND NEW.incidencia_id <> incidencia_falla THEN
            RAISE EXCEPTION 'La falla y la incidencia seleccionadas deben corresponder al mismo reporte.';
        END IF;
        NEW.incidencia_id := incidencia_falla;
    END IF;

    IF NEW.incidencia_id IS NOT NULL THEN
        SELECT incidencia.computadora_id, incidencia.fecha_archivo IS NOT NULL
        INTO computadora_incidencia, incidencia_archivada
        FROM incidencia
        WHERE incidencia.incidencia_id = NEW.incidencia_id
        FOR NO KEY UPDATE;

        IF computadora_incidencia IS DISTINCT FROM NEW.computadora_id THEN
            RAISE EXCEPTION 'La incidencia % no corresponde al equipo del mantenimiento.', NEW.incidencia_id;
        END IF;

        IF incidencia_archivada THEN
            RAISE EXCEPTION 'La incidencia % está archivada.', NEW.incidencia_id;
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER trg_validar_mantenimiento ON mantenimiento;
CREATE TRIGGER trg_validar_mantenimiento
BEFORE INSERT OR UPDATE OF computadora_id, incidencia_id, falla_id, usuario_id, tipo ON mantenimiento
FOR EACH ROW EXECUTE FUNCTION fn_validar_mantenimiento();

COMMENT ON TABLE incidencia IS 'Reporte sobre un equipo que puede ser objeto de diagnóstico y mantenimiento.';
COMMENT ON COLUMN falla.estado_verificacion IS 'Identifica si la falla se confirmó técnicamente. Las filas heredadas requieren revisión.';

CREATE OR REPLACE VIEW vw_fallas_recurrentes AS
SELECT
    computadora.computadora_id,
    computadora.codigo_qr,
    computadora.numero_serie,
    categoria_falla.nombre AS categoria_falla,
    tipo_falla.tipo_falla_id,
    tipo_falla.nombre AS tipo_falla,
    COUNT(*) AS frecuencia,
    MAX(falla.fecha_registro) AS ultima_identificacion
FROM falla
JOIN incidencia ON incidencia.incidencia_id = falla.incidencia_id
JOIN computadora ON computadora.computadora_id = incidencia.computadora_id
JOIN tipo_falla ON tipo_falla.tipo_falla_id = falla.tipo_falla_id
JOIN categoria_falla ON categoria_falla.categoria_falla_id = tipo_falla.categoria_falla_id
WHERE falla.estado_verificacion = 'CONFIRMADA'
GROUP BY computadora.computadora_id, computadora.codigo_qr, computadora.numero_serie,
    categoria_falla.nombre, tipo_falla.tipo_falla_id, tipo_falla.nombre
HAVING COUNT(*) > 1;
