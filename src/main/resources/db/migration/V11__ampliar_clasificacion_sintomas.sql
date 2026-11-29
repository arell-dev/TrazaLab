INSERT INTO categoria_falla (nombre) VALUES
    ('Acceso y seguridad'),
    ('Condición física'),
    ('Otros')
ON CONFLICT (nombre) DO NOTHING;

INSERT INTO tipo_falla (categoria_falla_id, nombre)
SELECT categoria_falla.categoria_falla_id, tipo.nombre
FROM categoria_falla
CROSS JOIN (VALUES
    ('Hardware', 'Tarjeta madre'),
    ('Hardware', 'Procesador'),
    ('Hardware', 'Ventilador o ruido inusual'),
    ('Hardware', 'Pantalla o salida de video'),
    ('Hardware', 'Puertos del equipo'),
    ('Hardware', 'Falla al encender'),
    ('Energía', 'Cable o conector de alimentación'),
    ('Energía', 'Batería o UPS'),
    ('Energía', 'Cortes o reinicios inesperados'),
    ('Red/Conectividad', 'Conexión Wi-Fi'),
    ('Red/Conectividad', 'Conexión por cable Ethernet'),
    ('Red/Conectividad', 'Conexión intermitente'),
    ('Red/Conectividad', 'Acceso a servicios de red'),
    ('Software', 'Controlador o driver'),
    ('Software', 'Actualización del sistema o aplicación'),
    ('Software', 'Error o cierre inesperado'),
    ('Software', 'Rendimiento de una aplicación'),
    ('Periféricos', 'Monitor'),
    ('Periféricos', 'Impresora'),
    ('Periféricos', 'Audio o cámara'),
    ('Periféricos', 'Puerto USB o periférico externo'),
    ('Acceso y seguridad', 'Inicio de sesión o cuenta'),
    ('Acceso y seguridad', 'Permiso de acceso'),
    ('Acceso y seguridad', 'Comportamiento sospechoso'),
    ('Condición física', 'Daño visible en el equipo'),
    ('Condición física', 'Exposición a líquido o humedad'),
    ('Condición física', 'Polvo o suciedad inusual'),
    ('Otros', 'Otro')
) AS tipo(categoria, nombre)
WHERE categoria_falla.nombre = tipo.categoria
ON CONFLICT (categoria_falla_id, nombre) DO NOTHING;

ALTER TABLE incidencia
    ADD COLUMN detalle_clasificacion_personalizada VARCHAR(160),
    ADD CONSTRAINT ck_incidencia_detalle_clasificacion_no_vacio
        CHECK (detalle_clasificacion_personalizada IS NULL
            OR btrim(detalle_clasificacion_personalizada) <> '');

CREATE OR REPLACE FUNCTION fn_validar_clasificacion_sintoma_reportada()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    nombre_tipo VARCHAR(80);
    nombre_categoria VARCHAR(60);
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF NEW.tipo_falla_reportada_id IS NOT DISTINCT FROM OLD.tipo_falla_reportada_id
            AND NEW.detalle_clasificacion_personalizada IS NOT DISTINCT FROM OLD.detalle_clasificacion_personalizada THEN
            RETURN NEW;
        END IF;
    END IF;

    IF NEW.tipo_falla_reportada_id IS NULL THEN
        RAISE EXCEPTION 'Selecciona una clasificación del síntoma reportado.';
    END IF;

    SELECT tipo_falla.nombre, categoria_falla.nombre
    INTO nombre_tipo, nombre_categoria
    FROM tipo_falla
    JOIN categoria_falla
        ON categoria_falla.categoria_falla_id = tipo_falla.categoria_falla_id
    WHERE tipo_falla.tipo_falla_id = NEW.tipo_falla_reportada_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'La clasificación seleccionada no existe.';
    END IF;

    IF nombre_categoria = 'Otros' AND nombre_tipo = 'Otro' THEN
        IF NEW.detalle_clasificacion_personalizada IS NULL
            OR btrim(NEW.detalle_clasificacion_personalizada) = '' THEN
            RAISE EXCEPTION 'Describe el síntoma personalizado de la opción Otro.';
        END IF;
        NEW.detalle_clasificacion_personalizada := btrim(NEW.detalle_clasificacion_personalizada);
    ELSIF NEW.detalle_clasificacion_personalizada IS NOT NULL THEN
        RAISE EXCEPTION 'El detalle personalizado solo se utiliza con la opción Otro.';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_validar_clasificacion_sintoma_reportada
BEFORE INSERT OR UPDATE OF tipo_falla_reportada_id, detalle_clasificacion_personalizada
ON incidencia
FOR EACH ROW EXECUTE FUNCTION fn_validar_clasificacion_sintoma_reportada();
