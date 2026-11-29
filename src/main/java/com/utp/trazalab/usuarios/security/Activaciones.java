package com.utp.trazalab.usuarios.security;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Activaciones {
    private static final Logger REGISTRO = LoggerFactory.getLogger(Activaciones.class);
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final CuentasSeguridad cuentas;
    private final SesionesAutenticadas sesiones;
    private final PasswordEncoder contrasenas;

    public Activaciones(JdbcTemplate jdbc, CuentasSeguridad cuentas, SesionesAutenticadas sesiones, PasswordEncoder contrasenas) {
        this.jdbc = jdbc;
        this.cuentas = cuentas;
        this.sesiones = sesiones;
        this.contrasenas = contrasenas;
    }

    @Transactional
    public String emitir(String correo, boolean recuperar) {
        CuentasSeguridad.Cuenta cuenta = cuentas.porCorreo(correo)
                .flatMap(encontrada -> cuentas.bloquear(encontrada.usuarioId()))
                .filter(actual -> actual.correo().equalsIgnoreCase(correo))
                .orElseThrow(() -> new IllegalArgumentException("Se requiere una cuenta activa con contraseña."));
        long version = cuenta.version();

        if (recuperar) {
            jdbc.update("DELETE FROM user_entities WHERE usuario_id = ?", cuenta.usuarioId());
            jdbc.update("DELETE FROM navegador_confiable WHERE usuario_id = ?", cuenta.usuarioId());
            jdbc.update("UPDATE usuario SET version_seguridad = version_seguridad + 1 WHERE usuario_id = ?", cuenta.usuarioId());
            jdbc.update("""
                    UPDATE sesion_autenticada SET revocada = statement_timestamp()
                    WHERE usuario_id = ? AND revocada IS NULL
                    """, cuenta.usuarioId());
            jdbc.update("DELETE FROM codigo_activacion WHERE usuario_id = ?", cuenta.usuarioId());
            REGISTRO.info("Recuperación iniciada para usuario_id={}", cuenta.usuarioId());
            return null;
        } else if (tieneLlaves(cuenta.usuarioId())) {
            throw new IllegalArgumentException("La cuenta ya tiene llaves. Usa recuperación tras comprobar su identidad.");
        }

        byte[] aleatorio = new byte[24];
        ALEATORIO.nextBytes(aleatorio);
        String codigo = Base64.getUrlEncoder().withoutPadding().encodeToString(aleatorio);
        jdbc.update("""
                INSERT INTO codigo_activacion (codigo_id, usuario_id, version_seguridad, codigo_hash, vence)
                VALUES (?, ?, ?, ?, statement_timestamp() + INTERVAL '24 hours')
                ON CONFLICT (usuario_id) DO UPDATE SET
                    codigo_id = EXCLUDED.codigo_id, version_seguridad = EXCLUDED.version_seguridad,
                    codigo_hash = EXCLUDED.codigo_hash, vence = EXCLUDED.vence, intentos = 0
                """, UUID.randomUUID(), cuenta.usuarioId(), version, contrasenas.encode(codigo));
        REGISTRO.info("Activación emitida para usuario_id={}, recuperación={}", cuenta.usuarioId(), recuperar);
        return codigo;
    }

    @Transactional
    public Optional<UUID> verificar(IdentidadSesion identidad, String navegadorId, String codigo) {
        SesionesAutenticadas.Estado sesion = sesiones.bloquear(identidad, navegadorId);
        if (sesion.completa() || tieneLlaves(identidad.usuarioId())) {
            return Optional.empty();
        }

        Optional<UUID> resultado = jdbc.query("""
                UPDATE codigo_activacion SET intentos = intentos + 1
                WHERE usuario_id = ? AND version_seguridad = ? AND vence > statement_timestamp() AND intentos < 5
                RETURNING codigo_id, codigo_hash
                """, (fila, indice) -> new Codigo(fila.getObject("codigo_id", UUID.class), fila.getString("codigo_hash")),
                identidad.usuarioId(), sesion.version()).stream()
                .filter(activacion -> codigo != null && codigo.length() == 32 && contrasenas.matches(codigo, activacion.hash()))
                .map(Codigo::id).findFirst();
        REGISTRO.info("Activación comprobada para usuario_id={}, aceptada={}", identidad.usuarioId(), resultado.isPresent());
        return resultado;
    }

    boolean tieneLlaves(int usuarioId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM user_credentials c JOIN user_entities e ON e.id = c.user_entity_user_id
                    WHERE e.usuario_id = ?
                )
                """, Boolean.class, usuarioId));
    }

    boolean consumir(SesionesAutenticadas.Estado sesion, UUID codigoId) {
        return codigoId != null && jdbc.update("""
                DELETE FROM codigo_activacion
                WHERE usuario_id = ? AND codigo_id = ? AND version_seguridad = ? AND vence > statement_timestamp()
                """, sesion.identidad().usuarioId(), codigoId, sesion.version()) == 1;
    }

    private record Codigo(UUID id, String hash) {
    }
}
