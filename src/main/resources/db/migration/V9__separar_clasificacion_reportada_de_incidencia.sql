ALTER TABLE incidencia
    ADD COLUMN tipo_falla_reportada_id INTEGER,
    ADD CONSTRAINT fk_incidencia_tipo_falla_reportada
        FOREIGN KEY (tipo_falla_reportada_id) REFERENCES tipo_falla (tipo_falla_id);

UPDATE incidencia
SET tipo_falla_reportada_id = (
    SELECT falla.tipo_falla_id
    FROM falla
    WHERE falla.incidencia_id = incidencia.incidencia_id
    ORDER BY falla.falla_id DESC
    LIMIT 1
);
