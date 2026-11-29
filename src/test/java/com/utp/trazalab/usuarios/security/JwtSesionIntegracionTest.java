package com.utp.trazalab.usuarios.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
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
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "logging.file.name=")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class JwtSesionIntegracionTest {
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");
    private static final KeyPair CLAVES = generarClaves();
    private static final Path ARCHIVO_CLAVE = guardarClave();

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder contrasenas;
    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper json;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        propiedades.add("spring.datasource.username", POSTGRES::getUsername);
        propiedades.add("spring.datasource.password", POSTGRES::getPassword);
        propiedades.add("trazalab.security.jwt.private-key", () -> ARCHIVO_CLAVE.toUri().toString());
    }

    @Test
    void bearerConservaLaSesionWebYRechazaJwtInvalidos() throws Exception {
        String correo = "jwt-sesion@prueba.local";
        String clave = "clave-de-ensayo";
        Integer usuarioId = jdbc.queryForObject("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Cuenta', 'JWT', ?, ? FROM rol WHERE nombre = 'Docente'
                RETURNING usuario_id
                """, Integer.class, correo, contrasenas.encode(clave));
        var login = mvc.perform(post("/usuarios/login").servletPath("/usuarios/login").with(csrf())
                        .param("username", correo).param("password", clave))
                .andExpect(redirectedUrl("/disponibilidad"))
                .andReturn();
        Cookie cookie = login.getResponse().getCookie("SESSION");
        assertNotNull(cookie);
        jdbc.update("UPDATE sesion_autenticada SET verificada = statement_timestamp() WHERE usuario_id = ?", usuarioId);
        UUID sesion = jdbc.queryForObject("SELECT sesion_id FROM sesion_autenticada WHERE usuario_id = ?", UUID.class, usuarioId);
        var emitido = mvc.perform(post("/usuarios/seguridad/tokens").cookie(cookie).with(csrf()))
                .andExpect(status().isOk()).andReturn();
        String token = json.readTree(emitido.getResponse().getContentAsString()).get("token").asString();

        mvc.perform(get("/api/v1/computadoras/buscar").cookie(cookie).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(get("/disponibilidad").cookie(cookie)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/computadoras/historial").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/computadoras/buscar")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + token + "alterado"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + crearToken(usuarioId, sesion, "otra-audiencia", Instant.now())))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + crearToken(usuarioId, sesion, "trazalab-api", Instant.now().minusSeconds(600))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + crearToken(usuarioId, sesion, "trazalab-api", Instant.now(), "otro-emisor", "at+jwt", null)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + crearToken(usuarioId, sesion, "trazalab-api", Instant.now(), "http://localhost:8080", "JWT", null)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + crearToken(usuarioId, sesion, "trazalab-api", Instant.now(), "http://localhost:8080", "at+jwt", "clave-desconocida")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + crearToken(usuarioId, sesion, "trazalab-api", Instant.now().plusSeconds(60))))
                .andExpect(status().isUnauthorized());
        jdbc.update("UPDATE usuario SET estado = 'inactivo' WHERE usuario_id = ?", usuarioId);
        mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiAplicaLosPermisosDeLosCincoRoles() throws Exception {
        String[] roles = {"Administrador", "Técnico de Soporte", "Técnico de Laboratorio", "Responsable", "Docente"};
        for (int indice = 0; indice < roles.length; indice++) {
            Integer usuarioId = jdbc.queryForObject("""
                    INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                    SELECT rol_id, 'Cuenta', 'Rol', ?, ? FROM rol WHERE nombre = ? RETURNING usuario_id
                    """, Integer.class, "rol-" + indice + "@prueba.local", contrasenas.encode("clave-de-ensayo"), roles[indice]);
            UUID sesion = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO sesion_autenticada (sesion_id, usuario_id, version_seguridad, navegador_id, inicio, ultimo_acceso, verificada, navegador, completa)
                    VALUES (?, ?, 0, ?, statement_timestamp(), statement_timestamp(), statement_timestamp(), 'Prueba', TRUE)
                    """, sesion, usuarioId, UUID.randomUUID().toString());
            String bearer = "Bearer " + crearToken(usuarioId, sesion, "trazalab-api", Instant.now());

            mvc.perform(get("/api/v1/computadoras/buscar").header("Authorization", bearer)).andExpect(status().isOk());
            mvc.perform(get("/api/v1/computadoras/verificacion").header("Authorization", bearer)).andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/computadoras/historial").header("Authorization", bearer))
                    .andExpect(status().is(indice == 4 ? 403 : 400));
            mvc.perform(get("/api/v1/mantenimientos/equipo").header("Authorization", bearer))
                    .andExpect(status().is(indice >= 3 ? 403 : 400));
        }
    }

    private static String crearToken(int usuarioId, UUID sesion, String audiencia, Instant emitido) throws Exception {
        return crearToken(usuarioId, sesion, audiencia, emitido, "http://localhost:8080", "at+jwt", null);
    }

    private static String crearToken(int usuarioId, UUID sesion, String audiencia, Instant emitido, String emisor, String tipo, String identificador) throws Exception {
        var publica = new RSAKey.Builder((RSAPublicKey) CLAVES.getPublic()).keyIDFromThumbprint().build();
        var cabecera = new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType(tipo))
                .keyID(identificador == null ? publica.getKeyID() : identificador).build();
        var claims = new JWTClaimsSet.Builder().issuer(emisor).audience(audiencia)
                .subject(Integer.toString(usuarioId)).claim("sid", sesion.toString())
                .issueTime(Date.from(emitido)).notBeforeTime(Date.from(emitido)).expirationTime(Date.from(emitido.plusSeconds(300))).build();
        var token = new SignedJWT(cabecera, claims);
        token.sign(new RSASSASigner((RSAPrivateKey) CLAVES.getPrivate()));
        return token.serialize();
    }

    private static KeyPair generarClaves() {
        try {
            KeyPairGenerator generador = KeyPairGenerator.getInstance("RSA");
            generador.initialize(2048);
            return generador.generateKeyPair();
        } catch (Exception excepcion) {
            throw new IllegalStateException(excepcion);
        }
    }

    private static Path guardarClave() {
        try {
            Path archivo = Files.createTempFile("trazalab-jwt-test-", ".pem");
            archivo.toFile().deleteOnExit();
            String cuerpo = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(CLAVES.getPrivate().getEncoded());
            Files.writeString(archivo, "-----BEGIN PRIVATE KEY-----\n" + cuerpo + "\n-----END PRIVATE KEY-----\n", StandardCharsets.US_ASCII);
            return archivo;
        } catch (Exception excepcion) {
            throw new IllegalStateException(excepcion);
        }
    }
}
