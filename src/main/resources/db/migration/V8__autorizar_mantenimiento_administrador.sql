CREATE OR REPLACE FUNCTION fn_validar_mantenimiento()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_estado_usuario VARCHAR(15);
    v_rol_nombre VARCHAR(60);
    v_computadora_falla INTEGER;
BEGIN
    SELECT u.estado, r.nombre
      INTO v_estado_usuario, v_rol_nombre
      FROM usuario u
      JOIN rol r ON r.rol_id = u.rol_id
     WHERE u.usuario_id = NEW.usuario_id;

    IF v_estado_usuario IS NULL THEN
        RAISE EXCEPTION 'El usuario % no existe o no tiene rol asignado.', NEW.usuario_id;
    END IF;

    IF v_estado_usuario <> 'activo' THEN
        RAISE EXCEPTION 'El usuario % está inactivo y no puede registrar mantenimiento.', NEW.usuario_id;
    END IF;

    IF v_rol_nombre NOT IN ('Administrador', 'Técnico de Soporte', 'Técnico de Laboratorio') THEN
        RAISE EXCEPTION 'El rol % del usuario % no permite registrar mantenimiento.', v_rol_nombre, NEW.usuario_id;
    END IF;

    IF NEW.tipo = 'correctivo' AND NEW.falla_id IS NULL THEN
        RAISE EXCEPTION 'Un mantenimiento correctivo debe estar asociado a una falla.';
    END IF;

    IF NEW.falla_id IS NOT NULL THEN
        SELECT i.computadora_id
          INTO v_computadora_falla
          FROM falla f
          JOIN incidencia i ON i.incidencia_id = f.incidencia_id
         WHERE f.falla_id = NEW.falla_id;

        IF v_computadora_falla IS NULL THEN
            RAISE EXCEPTION 'La falla % no existe o no está asociada a una incidencia válida.', NEW.falla_id;
        END IF;

        IF v_computadora_falla <> NEW.computadora_id THEN
            RAISE EXCEPTION
                'La falla % pertenece a la computadora %, pero el mantenimiento indica la computadora %.',
                NEW.falla_id, v_computadora_falla, NEW.computadora_id;
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

COMMENT ON COLUMN mantenimiento.usuario_id IS 'Cuenta activa autorizada que registra la intervención.';
