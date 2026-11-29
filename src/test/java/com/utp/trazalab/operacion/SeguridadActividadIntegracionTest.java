package com.utp.trazalab.operacion;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"trazalab.actividad.habilitada=true", "logging.file.name="})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class SeguridadActividadIntegracionTest {
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void configurarPostgres(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        propiedades.add("spring.datasource.username", POSTGRES::getUsername);
        propiedades.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired private MockMvc mvc;
    @Autowired private ControlActividad actividad;
    @Autowired private PasswordEncoder contrasenas;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void cadenaRealAdmiteSaludYRechazaLoginYSesionesDuranteDrenaje() throws Exception {
        String correoPendiente = "pendiente-drenaje@prueba.local";
        String correoVerificado = "verificado-drenaje@prueba.local";
        String contrasena = "clave-de-integracion";
        crearDocente(correoPendiente, contrasena);
        crearDocente(correoVerificado, contrasena);
        jdbc.update("""
                INSERT INTO user_entities (id, name, display_name)
                SELECT 'aWQ', usuario_id::text, correo FROM usuario WHERE correo = ?
                """, correoPendiente);
        jdbc.update("""
                INSERT INTO user_credentials (credential_id, user_entity_user_id, public_key, signature_count,
                    uv_initialized, backup_eligible, authenticator_transports, public_key_credential_type, backup_state,
                    attestation_object, attestation_client_data_json, created, last_used, label)
                VALUES ('a2V5', 'aWQ', decode('01', 'hex'), 0, true, false, '', 'public-key', false,
                    decode('01', 'hex'), decode('01', 'hex'), statement_timestamp(), statement_timestamp(), 'Ensayo')
                """);

        Cookie pendiente = iniciarSesion(correoPendiente, contrasena, "/usuarios/verificar");
        Cookie verificada = iniciarSesion(correoVerificado, contrasena, "/disponibilidad");
        // La prueba de drenaje parte de una sesión ya verificada en el registro de seguridad.
        jdbc.update("""
                UPDATE sesion_autenticada SET verificada = statement_timestamp()
                WHERE usuario_id = (SELECT usuario_id FROM usuario WHERE correo = ?)
                """, correoVerificado);

        mvc.perform(get("/usuarios/verificar").cookie(pendiente)).andExpect(status().isOk());
        mvc.perform(get("/disponibilidad").cookie(pendiente))
                .andExpect(redirectedUrl("/usuarios/verificar"));
        mvc.perform(get("/disponibilidad").cookie(verificada)).andExpect(status().isOk());

        assertTrue(actividad.iniciarDrenaje(Duration.ofNanos(1)));
        try {
            mvc.perform(get("/health").servletPath("/health").cookie(verificada)).andExpect(status().isOk());
            mvc.perform(get("/db-health").servletPath("/db-health")).andExpect(status().isOk());
            mvc.perform(get("/api/health").servletPath("/api/health")).andExpect(status().isOk());
            mvc.perform(get("/api/temporizador").servletPath("/api/temporizador"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-TrazaLab-Draining", "true"));
            mvc.perform(post("/usuarios/login").servletPath("/usuarios/login").with(csrf())
                            .param("username", correoPendiente).param("password", contrasena))
                    .andExpect(status().isServiceUnavailable());
            mvc.perform(get("/usuarios/verificar").cookie(pendiente)).andExpect(status().isServiceUnavailable());
            mvc.perform(get("/disponibilidad").cookie(verificada)).andExpect(status().isServiceUnavailable());
        } finally {
            actividad.cancelarDrenaje();
        }

        mvc.perform(get("/usuarios/verificar").cookie(pendiente)).andExpect(status().isOk());
        mvc.perform(get("/disponibilidad").cookie(verificada)).andExpect(status().isOk());
    }

    private void crearDocente(String correo, String contrasena) {
        jdbc.update("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Docente', 'Drenaje', ?, ? FROM rol WHERE nombre = 'Docente'
                """, correo, contrasenas.encode(contrasena));
    }

    private Cookie iniciarSesion(String correo, String contrasena, String destino) throws Exception {
        var resultado = mvc.perform(post("/usuarios/login").servletPath("/usuarios/login").with(csrf())
                        .param("username", correo).param("password", contrasena))
                .andExpect(redirectedUrl(destino))
                .andReturn();
        var respuesta = resultado.getResponse();
        Cookie sesion = respuesta.getCookie("SESSION");
        assertNotNull(sesion, "Spring Session debe emitir una cookie de sesión en MockMvc.");
        return sesion;
    }
}
