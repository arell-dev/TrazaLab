ALTER TABLE sesion_autenticada ADD COLUMN completa BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE sesion_autenticada SET completa = TRUE WHERE verificada IS NOT NULL;

CREATE TABLE navegador_confiable (
    usuario_id INTEGER NOT NULL REFERENCES usuario (usuario_id) ON DELETE CASCADE,
    token_hash CHAR(64) NOT NULL,
    version_seguridad BIGINT NOT NULL,
    vence TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (usuario_id, token_hash)
);

CREATE INDEX ix_navegador_confiable_vence ON navegador_confiable (vence);
