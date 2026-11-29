package com.utp.trazalab.usuarios.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class NavegadoresConfiables {
    private static final String NOMBRE_COOKIE = "TRAZALAB_NAVEGADOR";
    private static final Duration DURACION = Duration.ofDays(90);
    private final SecureRandom aleatorio = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final boolean cookieSegura;

    public NavegadoresConfiables(JdbcTemplate jdbc, @Value("${server.servlet.session.cookie.secure:false}") boolean cookieSegura) {
        this.jdbc = jdbc;
        this.cookieSegura = cookieSegura;
    }

    String obtener(HttpServletRequest solicitud) {
        Cookie[] cookies = solicitud.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (NOMBRE_COOKIE.equals(cookie.getName()) && cookie.getValue().matches("[A-Za-z0-9_-]{43}")) {
                return cookie.getValue();
            }
        }
        return null;
    }

    boolean reconocido(int usuarioId, long version, String token) {
        if (token == null) {
            return false;
        }
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM navegador_confiable
                    WHERE usuario_id = ? AND version_seguridad = ? AND token_hash = ? AND vence > statement_timestamp())
                """, Boolean.class, usuarioId, version, hash(token)));
    }

    String nuevo() {
        byte[] bytes = new byte[32];
        aleatorio.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    void guardar(SesionesAutenticadas.Estado sesion, String token) {
        jdbc.update("""
                INSERT INTO navegador_confiable (usuario_id, token_hash, version_seguridad, vence)
                VALUES (?, ?, ?, statement_timestamp() + INTERVAL '90 days')
                ON CONFLICT (usuario_id, token_hash) DO UPDATE SET
                    version_seguridad = EXCLUDED.version_seguridad, vence = EXCLUDED.vence
                """, sesion.identidad().usuarioId(), hash(token), sesion.version());
    }

    void establecerCookie(HttpServletRequest solicitud, HttpServletResponse respuesta, String token) {
        String ruta = solicitud.getContextPath().isEmpty() ? "/" : solicitud.getContextPath();
        ResponseCookie cookie = ResponseCookie.from(NOMBRE_COOKIE, token).httpOnly(true).secure(cookieSegura)
                .sameSite("Lax").path(ruta).maxAge(DURACION).build();
        respuesta.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException excepcion) {
            throw new IllegalStateException(excepcion);
        }
    }
}
