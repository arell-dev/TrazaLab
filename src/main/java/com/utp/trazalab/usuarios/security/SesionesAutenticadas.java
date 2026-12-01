package com.utp.trazalab.usuarios.security;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SesionesAutenticadas {
    private static final String VIGENTE = """
            s.revocada IS NULL
            AND s.version_seguridad = u.version_seguridad
            AND u.estado = 'activo' AND u.password_hash IS NOT NULL AND u.password_hash <> ''
            AND s.inicio > statement_timestamp() - INTERVAL '8 hours'
            AND s.ultimo_acceso > statement_timestamp() - INTERVAL '30 minutes'
            AND (s.completa OR s.inicio > statement_timestamp() - INTERVAL '10 minutes')
            """;
    private static final String CAMPOS = """
            s.sesion_id, u.usuario_id, u.correo, s.version_seguridad,
            r.nombre AS rol, s.completa,
            COALESCE(s.verificada > statement_timestamp() - INTERVAL '5 minutes', FALSE) AS reciente
            """;

    private final JdbcTemplate jdbc;
    private final CuentasSeguridad cuentas;
    private final NavegadoresConfiables navegadores;

    public SesionesAutenticadas(JdbcTemplate jdbc, CuentasSeguridad cuentas, NavegadoresConfiables navegadores) {
        this.jdbc = jdbc;
        this.cuentas = cuentas;
        this.navegadores = navegadores;
    }

    @Transactional
    public Estado iniciar(UsuarioDetailsService.CuentaContrasena principal, String navegadorId, String navegador, String tokenNavegador) {
        CuentasSeguridad.Cuenta cuenta = cuentas.bloquear(principal.usuarioId())
                .filter(actual -> actual.version() == principal.version() && actual.correo().equals(principal.getUsername()))
                .orElseThrow(SesionesAutenticadas::sinSesion);
        UUID id = UUID.randomUUID();
        boolean tieneLlaves = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM user_credentials c JOIN user_entities e ON e.id = c.user_entity_user_id
                    WHERE e.usuario_id = ?)
                """, Boolean.class, cuenta.usuarioId()));
        boolean completa = !tieneLlaves || navegadores.reconocido(cuenta.usuarioId(), cuenta.version(), tokenNavegador);
        String agente = navegador == null || navegador.isBlank() ? "Navegador" : navegador.substring(0, Math.min(navegador.length(), 250));
        jdbc.update("""
                INSERT INTO sesion_autenticada (sesion_id, usuario_id, version_seguridad, navegador_id, inicio, ultimo_acceso, navegador, completa)
                VALUES (?, ?, ?, ?, statement_timestamp(), statement_timestamp(), ?, ?)
                """, id, cuenta.usuarioId(), cuenta.version(), navegadorId, agente, completa);
        return new Estado(new IdentidadSesion(id, cuenta.usuarioId(), cuenta.correo()), cuenta.version(), cuenta.autoridad(), completa, false);
    }

    public Optional<Estado> web(IdentidadSesion identidad, String navegadorId) {
        return jdbc.query("""
                UPDATE sesion_autenticada s SET ultimo_acceso = statement_timestamp()
                FROM usuario u JOIN rol r ON r.rol_id = u.rol_id
                WHERE s.usuario_id = u.usuario_id AND s.sesion_id = ? AND u.usuario_id = ? AND s.navegador_id = ?
                AND
                """ + VIGENTE + " RETURNING " + CAMPOS, this::estado,
                identidad.sesionId(), identidad.usuarioId(), navegadorId).stream().findFirst();
    }

    public Optional<Estado> api(UUID sesionId, int usuarioId) {
        return buscar(sesionId, usuarioId, " AND s.completa");
    }

    Optional<Estado> webPasiva(IdentidadSesion identidad, String navegadorId) {
        return jdbc.query("""
                SELECT
                """ + CAMPOS + """
                FROM sesion_autenticada s JOIN usuario u ON u.usuario_id = s.usuario_id JOIN rol r ON r.rol_id = u.rol_id
                WHERE s.sesion_id = ? AND u.usuario_id = ? AND s.navegador_id = ? AND
                """ + VIGENTE, this::estado, identidad.sesionId(), identidad.usuarioId(), navegadorId).stream().findFirst();
    }

    public boolean conservaPermiso(IdentidadSesion identidad, Permiso permiso) {
        return api(identidad.sesionId(), identidad.usuarioId())
                .map(estado -> permiso.permite(estado.autoridad())).orElse(false);
    }

    Estado bloquear(IdentidadSesion identidad, String navegadorId) {
        CuentasSeguridad.Cuenta cuenta = cuentas.bloquear(identidad.usuarioId()).orElseThrow(SesionesAutenticadas::sinSesion);
        return jdbc.query("""
                SELECT
                """ + CAMPOS + """
                FROM sesion_autenticada s JOIN usuario u ON u.usuario_id = s.usuario_id JOIN rol r ON r.rol_id = u.rol_id
                WHERE s.sesion_id = ? AND s.usuario_id = ? AND s.navegador_id = ? AND
                """ + VIGENTE + " FOR UPDATE OF s", this::estado, identidad.sesionId(), cuenta.usuarioId(), navegadorId)
                .stream().findFirst().orElseThrow(SesionesAutenticadas::sinSesion);
    }

    void confirmar(IdentidadSesion identidad, String navegadorActual, String navegadorNuevo) {
        int actualizadas = jdbc.update("""
                UPDATE sesion_autenticada
                SET completa = TRUE, verificada = statement_timestamp(), ultimo_acceso = statement_timestamp(), navegador_id = ?
                WHERE sesion_id = ? AND usuario_id = ? AND navegador_id = ? AND revocada IS NULL
                """, navegadorNuevo, identidad.sesionId(), identidad.usuarioId(), navegadorActual);
        if (actualizadas != 1) {
            throw sinSesion();
        }
    }

    public void revocar(int usuarioId, UUID sesionId) {
        jdbc.update("""
                UPDATE sesion_autenticada SET revocada = statement_timestamp()
                WHERE sesion_id = ? AND usuario_id = ? AND revocada IS NULL
                """, sesionId, usuarioId);
    }

    public List<SesionVisible> listar(IdentidadSesion identidad) {
        return jdbc.query("""
                SELECT s.sesion_id, s.inicio, s.ultimo_acceso, s.navegador
                FROM sesion_autenticada s JOIN usuario u USING (usuario_id)
                WHERE s.usuario_id = ? AND s.completa AND
                """ + VIGENTE + " ORDER BY s.ultimo_acceso DESC", (fila, indice) -> new SesionVisible(
                fila.getObject("sesion_id", UUID.class), fila.getObject("inicio", OffsetDateTime.class).toInstant(),
                fila.getObject("ultimo_acceso", OffsetDateTime.class).toInstant(), fila.getString("navegador"),
                identidad.sesionId().equals(fila.getObject("sesion_id", UUID.class))), identidad.usuarioId());
    }

    @Scheduled(cron = "0 17 * * * *")
    public void limpiar() {
        jdbc.update("DELETE FROM sesion_autenticada WHERE inicio <= statement_timestamp() - INTERVAL '8 hours'");
        jdbc.update("DELETE FROM limite_login WHERE vence <= statement_timestamp()");
        jdbc.update("DELETE FROM codigo_activacion WHERE vence <= statement_timestamp()");
        jdbc.update("DELETE FROM desafio_webauthn WHERE vence <= statement_timestamp()");
        jdbc.update("DELETE FROM navegador_confiable WHERE vence <= statement_timestamp()");
    }

    private Optional<Estado> buscar(UUID sesionId, int usuarioId, String condicion) {
        return jdbc.query("""
                SELECT
                """ + CAMPOS + """
                FROM sesion_autenticada s JOIN usuario u ON u.usuario_id = s.usuario_id JOIN rol r ON r.rol_id = u.rol_id
                WHERE s.sesion_id = ? AND s.usuario_id = ? AND
                """ + VIGENTE + condicion, this::estado, sesionId, usuarioId).stream().findFirst();
    }

    private Estado estado(ResultSet fila, int indice) throws SQLException {
        IdentidadSesion identidad = new IdentidadSesion(fila.getObject("sesion_id", UUID.class), fila.getInt("usuario_id"), fila.getString("correo"));
        return new Estado(identidad, fila.getLong("version_seguridad"), "ROLE_" + fila.getString("rol"),
                fila.getBoolean("completa"), fila.getBoolean("reciente"));
    }

    static AccessDeniedException sinSesion() {
        return new AccessDeniedException("La sesión ya no está disponible.");
    }

    record Estado(IdentidadSesion identidad, long version, String autoridad, boolean completa, boolean reciente) {
        void exigirReciente() {
            if (!completa || !reciente) {
                throw new ReautenticacionRequerida();
            }
        }
    }

    public record SesionVisible(UUID id, Instant inicio, Instant ultimoAcceso, String navegador, boolean actual) {
    }
}
