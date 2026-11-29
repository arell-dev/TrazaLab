package com.utp.trazalab.usuarios.security;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = "logging.file.name=")
@Testcontainers(disabledWithoutDocker = true)
class ConfirmacionWebAuthnIntegracionTest {
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LlavesSeguridad llaves;

    @Autowired
    private SesionesAutenticadas sesiones;

    @Autowired
    private PasswordEncoder contrasenas;

    @MockitoBean
    private WebAuthnRelyingPartyOperations operaciones;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        propiedades.add("spring.datasource.username", POSTGRES::getUsername);
        propiedades.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void primerRegistroConfirmaLaSesionEnLaMismaTransaccionQueLaLlaveYElCodigo() {
        String correo = "confirmacion@prueba.local";
        int usuarioId = jdbc.queryForObject("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Cuenta', 'Prueba', ?, ?
                FROM rol WHERE nombre = 'Administrador' RETURNING usuario_id
                """, Integer.class, correo, contrasenas.encode("clave-de-ensayo"));
        var identidad = new IdentidadSesion(UUID.randomUUID(), usuarioId, correo);
        String navegadorAnterior = UUID.randomUUID().toString();
        String navegadorNuevo = UUID.randomUUID().toString();
        UUID codigo = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO sesion_autenticada (sesion_id, usuario_id, version_seguridad, navegador_id, inicio, ultimo_acceso, navegador)
                VALUES (?, ?, 0, ?, statement_timestamp(), statement_timestamp(), 'Ensayo')
                """, identidad.sesionId(), usuarioId, navegadorAnterior);
        jdbc.update("""
                INSERT INTO codigo_activacion (codigo_id, usuario_id, version_seguridad, codigo_hash, vence)
                VALUES (?, ?, 0, ?, statement_timestamp() + INTERVAL '24 hours')
                """, codigo, usuarioId, contrasenas.encode("codigo-de-ensayo"));
        String identidadWebAuthn = Bytes.random().toBase64UrlString();
        jdbc.update("INSERT INTO user_entities (id, name, display_name) VALUES (?, ?, ?)", identidadWebAuthn, Integer.toString(usuarioId), correo);

        var opciones = mock(PublicKeyCredentialCreationOptions.class);
        var desafio = new DesafiosWebAuthn.Desafio<>(opciones, codigo);
        var idLlave = Bytes.random();
        PublicKeyCredential.PublicKeyCredentialBuilder<AuthenticatorAttestationResponse> constructorCredencial = PublicKeyCredential.builder();
        constructorCredencial.id(idLlave.toBase64UrlString());
        constructorCredencial.rawId(idLlave);
        constructorCredencial.type(PublicKeyCredentialType.PUBLIC_KEY);
        constructorCredencial.response(mock(AuthenticatorAttestationResponse.class));
        PublicKeyCredential<AuthenticatorAttestationResponse> credencial = constructorCredencial.build();
        when(operaciones.registerCredential(any())).thenAnswer(registro -> {
            jdbc.update("""
                    INSERT INTO user_credentials (credential_id, user_entity_user_id, public_key, signature_count,
                        uv_initialized, backup_eligible, authenticator_transports, public_key_credential_type, backup_state,
                        attestation_object, attestation_client_data_json, created, last_used, label)
                    VALUES (?, ?, decode('01', 'hex'), 0, true, false, '', 'public-key', false,
                        decode('01', 'hex'), decode('01', 'hex'), statement_timestamp(), statement_timestamp(), 'Ensayo')
                    """, idLlave.toBase64UrlString(), identidadWebAuthn);
            return null;
        });

        assertThrows(AccessDeniedException.class, () -> llaves.verificarRegistro(identidad, navegadorAnterior, desafio, credencial, "Ensayo", () -> {
            throw SesionesAutenticadas.sinSesion();
        }, "token-de-ensayo"));
        assertFalse(llaveRegistrada(identidadWebAuthn));
        assertTrue(codigoVigente(codigo));
        assertTrue(sesiones.api(identidad.sesionId(), usuarioId).isEmpty());

        llaves.verificarRegistro(identidad, navegadorAnterior, desafio, credencial, "Ensayo", () -> navegadorNuevo, "token-de-ensayo");

        assertTrue(llaveRegistrada(identidadWebAuthn));
        assertFalse(codigoVigente(codigo));
        assertTrue(sesiones.web(identidad, navegadorAnterior).isEmpty());
        assertTrue(sesiones.web(identidad, navegadorNuevo).orElseThrow().reciente());
        assertTrue(sesiones.api(identidad.sesionId(), usuarioId).isPresent());
    }

    private boolean codigoVigente(UUID codigo) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM codigo_activacion WHERE codigo_id = ?)", Boolean.class, codigo));
    }

    private boolean llaveRegistrada(String identidadWebAuthn) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM user_credentials WHERE user_entity_user_id = ?)", Boolean.class, identidadWebAuthn));
    }
}
