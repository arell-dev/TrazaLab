package com.utp.trazalab.usuarios.security;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

@SpringBootTest(properties = "logging.file.name=")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class NavegadorConfiableIntegracionTest {
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private PasswordEncoder contrasenas;
    @Autowired private NavegadoresConfiables navegadores;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        propiedades.add("spring.datasource.username", POSTGRES::getUsername);
        propiedades.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void solicitaLlaveSoloEnNavegadorDesconocidoYOlvidaConfianzaAlCambiarCuenta() throws Exception {
        String correo = "navegador@prueba.local";
        String clave = "contrasena-de-ensayo";
        Integer usuarioId = jdbc.queryForObject("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Cuenta', 'Ensayo', ?, ? FROM rol WHERE nombre = 'Docente' RETURNING usuario_id
                """, Integer.class, correo, contrasenas.encode(clave));
        mvc.perform(post("/usuarios/login").with(csrf()).param("username", correo).param("password", clave))
                .andExpect(redirectedUrl("/disponibilidad"));

        jdbc.update("INSERT INTO user_entities (id, name, display_name) VALUES ('aWQ', ?, ?)", usuarioId.toString(), correo);
        jdbc.update("""
                INSERT INTO user_credentials (credential_id, user_entity_user_id, public_key, signature_count,
                    uv_initialized, backup_eligible, authenticator_transports, public_key_credential_type, backup_state,
                    attestation_object, attestation_client_data_json, created, last_used, label)
                VALUES ('a2V5', 'aWQ', decode('01', 'hex'), 0, true, false, '', 'public-key', false,
                    decode('01', 'hex'), decode('01', 'hex'), statement_timestamp(), statement_timestamp(), 'Prueba')
                """);
        String token = navegadores.nuevo();
        var estado = new SesionesAutenticadas.Estado(new IdentidadSesion(UUID.randomUUID(), usuarioId, correo), 0, "ROLE_Docente", true, true);
        navegadores.guardar(estado, token);
        assertTrue(navegadores.reconocido(usuarioId, 0, token));

        mvc.perform(post("/usuarios/login").with(csrf()).param("username", correo).param("password", clave))
                .andExpect(redirectedUrl("/usuarios/verificar"));
        mvc.perform(post("/usuarios/login").with(csrf()).cookie(new Cookie("TRAZALAB_NAVEGADOR", token))
                        .param("username", correo).param("password", clave))
                .andExpect(redirectedUrl("/disponibilidad"));

        jdbc.update("UPDATE usuario SET password_hash = ? WHERE usuario_id = ?", contrasenas.encode(clave), usuarioId);
        assertFalse(navegadores.reconocido(usuarioId, 1, token));
        mvc.perform(post("/usuarios/login").with(csrf()).cookie(new Cookie("TRAZALAB_NAVEGADOR", token))
                        .param("username", correo).param("password", clave))
                .andExpect(redirectedUrl("/usuarios/verificar"));
    }
}
