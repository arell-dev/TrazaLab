CREATE TABLE spring_session (
    primary_id CHAR(36) PRIMARY KEY,
    session_id CHAR(36) NOT NULL,
    creation_time BIGINT NOT NULL,
    last_access_time BIGINT NOT NULL,
    max_inactive_interval INTEGER NOT NULL,
    expiry_time BIGINT NOT NULL,
    principal_name VARCHAR(150)
);

CREATE UNIQUE INDEX spring_session_ix1 ON spring_session (session_id);
CREATE INDEX spring_session_ix2 ON spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON spring_session (principal_name);

CREATE TABLE spring_session_attributes (
    session_primary_id CHAR(36) NOT NULL REFERENCES spring_session (primary_id) ON DELETE CASCADE,
    attribute_name VARCHAR(200) NOT NULL,
    attribute_bytes BYTEA NOT NULL,
    PRIMARY KEY (session_primary_id, attribute_name)
);

ALTER TABLE usuario ADD COLUMN version_seguridad BIGINT NOT NULL DEFAULT 0;

CREATE FUNCTION fn_version_seguridad_usuario()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF ROW(OLD.correo, OLD.password_hash, OLD.rol_id, OLD.estado)
        IS DISTINCT FROM ROW(NEW.correo, NEW.password_hash, NEW.rol_id, NEW.estado) THEN
        NEW.version_seguridad := GREATEST(OLD.version_seguridad + 1, NEW.version_seguridad);
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_version_seguridad_usuario
BEFORE UPDATE OF correo, password_hash, rol_id, estado ON usuario
FOR EACH ROW EXECUTE FUNCTION fn_version_seguridad_usuario();

CREATE FUNCTION fn_version_seguridad_rol()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    UPDATE usuario
    SET version_seguridad = version_seguridad + 1
    WHERE rol_id = NEW.rol_id;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_version_seguridad_rol
AFTER UPDATE OF nombre ON rol
FOR EACH ROW WHEN (OLD.nombre IS DISTINCT FROM NEW.nombre)
EXECUTE FUNCTION fn_version_seguridad_rol();

CREATE TABLE sesion_autenticada (
    sesion_id UUID PRIMARY KEY,
    usuario_id INTEGER NOT NULL REFERENCES usuario (usuario_id) ON DELETE CASCADE,
    version_seguridad BIGINT NOT NULL,
    navegador_id VARCHAR(128) NOT NULL,
    inicio TIMESTAMPTZ NOT NULL,
    ultimo_acceso TIMESTAMPTZ NOT NULL,
    verificada TIMESTAMPTZ,
    revocada TIMESTAMPTZ,
    navegador VARCHAR(250) NOT NULL
);

CREATE INDEX ix_sesion_autenticada_usuario ON sesion_autenticada (usuario_id);
CREATE INDEX ix_sesion_autenticada_inicio ON sesion_autenticada (inicio);

CREATE TABLE codigo_activacion (
    codigo_id UUID PRIMARY KEY,
    usuario_id INTEGER NOT NULL UNIQUE REFERENCES usuario (usuario_id) ON DELETE CASCADE,
    version_seguridad BIGINT NOT NULL,
    codigo_hash VARCHAR(100) NOT NULL,
    vence TIMESTAMPTZ NOT NULL,
    intentos INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT ck_codigo_activacion_intentos CHECK (intentos BETWEEN 0 AND 5)
);

CREATE TABLE desafio_webauthn (
    sesion_id UUID NOT NULL REFERENCES sesion_autenticada (sesion_id) ON DELETE CASCADE,
    operacion VARCHAR(20) NOT NULL,
    opciones TEXT NOT NULL,
    codigo_id UUID,
    vence TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (sesion_id, operacion)
);

CREATE TABLE limite_login (
    clave CHAR(64) PRIMARY KEY,
    intentos INTEGER NOT NULL,
    vence TIMESTAMPTZ NOT NULL
);

-- Los nombres de estas dos tablas corresponden a los repositorios JDBC de Spring Security.
CREATE TABLE user_entities (
    id VARCHAR(86) PRIMARY KEY,
    name VARCHAR(150) NOT NULL UNIQUE,
    display_name VARCHAR(150) NOT NULL,
    usuario_id INTEGER GENERATED ALWAYS AS (CAST(name AS INTEGER)) STORED UNIQUE
        REFERENCES usuario (usuario_id) ON DELETE CASCADE
);

CREATE TABLE user_credentials (
    credential_id VARCHAR(2048) PRIMARY KEY,
    user_entity_user_id VARCHAR(86) NOT NULL REFERENCES user_entities (id) ON DELETE CASCADE,
    public_key BYTEA NOT NULL,
    signature_count BIGINT NOT NULL,
    uv_initialized BOOLEAN NOT NULL,
    backup_eligible BOOLEAN NOT NULL,
    authenticator_transports VARCHAR(128) NOT NULL,
    public_key_credential_type VARCHAR(24) NOT NULL,
    backup_state BOOLEAN NOT NULL,
    attestation_object BYTEA NOT NULL,
    attestation_client_data_json BYTEA NOT NULL,
    created TIMESTAMP NOT NULL,
    last_used TIMESTAMP NOT NULL,
    label VARCHAR(100) NOT NULL
);

CREATE INDEX ix_user_credentials_user ON user_credentials (user_entity_user_id);

CREATE FUNCTION fn_conservar_propietario_credencial()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.user_entity_user_id IS DISTINCT FROM NEW.user_entity_user_id THEN
        RAISE EXCEPTION 'La credencial WebAuthn ya pertenece a otra cuenta.' USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_conservar_propietario_credencial
BEFORE UPDATE OF user_entity_user_id ON user_credentials
FOR EACH ROW EXECUTE FUNCTION fn_conservar_propietario_credencial();
