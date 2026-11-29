package com.utp.trazalab.usuarios.security;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CuentasSeguridad {
    private static final String CONSULTA = """
            SELECT u.usuario_id, u.correo, u.password_hash, u.version_seguridad, r.nombre
            FROM usuario u
            JOIN rol r ON r.rol_id = u.rol_id
            WHERE u.estado = 'activo' AND u.password_hash IS NOT NULL AND u.password_hash <> ''
            """;

    private final JdbcTemplate jdbc;

    public CuentasSeguridad(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Cuenta> porCorreo(String correo) {
        return buscar(" AND lower(u.correo) = lower(?)", correo);
    }

    Optional<Cuenta> bloquear(int usuarioId) {
        return buscar(" AND u.usuario_id = ? FOR UPDATE OF u", usuarioId);
    }

    private Optional<Cuenta> buscar(String condicion, Object argumento) {
        return jdbc.query(CONSULTA + condicion, (fila, indice) -> new Cuenta(
                fila.getInt("usuario_id"), fila.getString("correo"), fila.getString("password_hash"),
                fila.getLong("version_seguridad"), "ROLE_" + fila.getString("nombre")), argumento)
                .stream().findFirst();
    }

    record Cuenta(int usuarioId, String correo, String hash, long version, String autoridad) {
    }
}
