package com.utp.trazalab.usuarios.security;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class LimiteLogin {
    private final JdbcTemplate jdbc;

    LimiteLogin(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean admitir(String correo, String origen) {
        String cuenta = correo == null ? "" : correo.strip().toLowerCase(Locale.ROOT);
        return cargar("origen:" + origen, 40) && cargar("cuenta:" + cuenta, 8);
    }

    boolean admitirMonitor(String dimension, String valor, int maximo) {
        return cargar("monitor:" + dimension + ":" + valor, maximo);
    }

    private boolean cargar(String valor, int maximo) {
        String clave = HexFormat.of().formatHex(sha256(valor));
        int filas = jdbc.update("""
                INSERT INTO limite_login (clave, intentos, vence)
                VALUES (?, 1, statement_timestamp() + INTERVAL '15 minutes')
                ON CONFLICT (clave) DO UPDATE SET
                    intentos = CASE WHEN limite_login.vence <= statement_timestamp() THEN 1 ELSE limite_login.intentos + 1 END,
                    vence = CASE WHEN limite_login.vence <= statement_timestamp() THEN EXCLUDED.vence ELSE limite_login.vence END
                WHERE limite_login.vence <= statement_timestamp() OR limite_login.intentos < ?
                """, clave, maximo);
        return filas != 0;
    }

    private byte[] sha256(String valor) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException excepcion) {
            throw new IllegalStateException(excepcion);
        }
    }
}
