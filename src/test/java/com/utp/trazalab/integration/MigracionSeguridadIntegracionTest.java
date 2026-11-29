package com.utp.trazalab.integration;

import com.utp.trazalab.usuarios.security.CuentasSeguridad;
import com.utp.trazalab.usuarios.security.SesionesAutenticadas;
import com.utp.trazalab.usuarios.security.NavegadoresConfiables;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
class MigracionSeguridadIntegracionTest {
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Test
    void actualizaElEsquemaConservandoCuentasEHistorialEInvalidaSesionesAnteCambiosSql() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("11").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        BCryptPasswordEncoder contrasenas = new BCryptPasswordEncoder(4);
        String hashAnterior = contrasenas.encode("clave-historica-de-prueba");
        Integer actor = jdbc.queryForObject("""
                INSERT INTO usuario (rol_id, nombres, apellidos, correo, password_hash)
                SELECT rol_id, 'Técnico', 'Histórico', 'historico@prueba.local', ?
                FROM rol WHERE nombre = 'Técnico de Soporte' RETURNING usuario_id
                """, Integer.class, hashAnterior);
        Integer equipo = jdbc.queryForObject("""
                INSERT INTO computadora (codigo_qr, numero_serie, marca, modelo, ubicacion_id)
                SELECT 'QR-SEGURIDAD', 'SERIE-SEGURIDAD', 'HP', 'Mini', ubicacion_id
                FROM ubicacion WHERE nombre = 'A0301' LIMIT 1 RETURNING computadora_id
                """, Integer.class);
        Integer incidencia = jdbc.queryForObject("""
                INSERT INTO incidencia (computadora_id, usuario_id, descripcion, tipo_falla_reportada_id)
                SELECT ?, ?, 'Reporte previo al cambio de autenticación', MIN(tipo_falla_id)
                FROM tipo_falla RETURNING incidencia_id
                """, Integer.class, equipo, actor);
        Integer mantenimiento = jdbc.queryForObject("""
                INSERT INTO mantenimiento (computadora_id, usuario_id, incidencia_id, tipo, descripcion)
                VALUES (?, ?, ?, 'preventivo', 'Trabajo técnico previo') RETURNING mantenimiento_id
                """, Integer.class, equipo, actor, incidencia);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertEquals(hashAnterior, jdbc.queryForObject("SELECT password_hash FROM usuario WHERE usuario_id = ?", String.class, actor));
        assertEquals("Técnico de Soporte", jdbc.queryForObject("""
                SELECT r.nombre FROM rol r JOIN usuario u USING (rol_id) WHERE u.usuario_id = ?
                """, String.class, actor));
        assertEquals(actor, jdbc.queryForObject("SELECT usuario_id FROM incidencia WHERE incidencia_id = ?", Integer.class, incidencia));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM mantenimiento WHERE mantenimiento_id = ? AND usuario_id = ? AND incidencia_id = ?
                """, Integer.class, mantenimiento, actor, incidencia));
        assertEquals(0L, jdbc.queryForObject("SELECT version_seguridad FROM usuario WHERE usuario_id = ?", Long.class, actor));

        SesionesAutenticadas sesiones = new SesionesAutenticadas(jdbc, new CuentasSeguridad(jdbc), new NavegadoresConfiables(jdbc, false));
        UUID sesionContrasena = crearSesion(jdbc, actor);
        assertTrue(sesiones.api(sesionContrasena, actor).isPresent());
        jdbc.update("UPDATE usuario SET password_hash = ? WHERE usuario_id = ?", contrasenas.encode("clave-nueva-de-prueba"), actor);
        assertTrue(sesiones.api(sesionContrasena, actor).isEmpty());

        UUID sesionRol = crearSesion(jdbc, actor);
        assertTrue(sesiones.api(sesionRol, actor).isPresent());
        jdbc.update("""
                UPDATE usuario SET rol_id = (SELECT rol_id FROM rol WHERE nombre = 'Técnico de Laboratorio')
                WHERE usuario_id = ?
                """, actor);
        assertTrue(sesiones.api(sesionRol, actor).isEmpty());

        UUID sesionEstado = crearSesion(jdbc, actor);
        assertTrue(sesiones.api(sesionEstado, actor).isPresent());
        jdbc.update("UPDATE usuario SET estado = 'inactivo' WHERE usuario_id = ?", actor);
        jdbc.update("UPDATE usuario SET estado = 'activo' WHERE usuario_id = ?", actor);
        assertTrue(sesiones.api(sesionEstado, actor).isEmpty());
    }

    private UUID crearSesion(JdbcTemplate jdbc, Integer actor) {
        UUID sesion = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO sesion_autenticada (sesion_id, usuario_id, version_seguridad, navegador_id,
                    inicio, ultimo_acceso, verificada, navegador, completa)
                SELECT ?, usuario_id, version_seguridad, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'Prueba', TRUE
                FROM usuario WHERE usuario_id = ?
                """, sesion, UUID.randomUUID().toString(), actor);
        return sesion;
    }
}
