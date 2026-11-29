package com.utp.trazalab.usuarios.security;

import java.util.UUID;
import java.util.Base64;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

@Repository
class DesafiosWebAuthn {
    enum Operacion { AUTENTICACION, REGISTRO }

    private final JdbcTemplate jdbc;
    DesafiosWebAuthn(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void guardar(IdentidadSesion identidad, Operacion operacion, Object opciones, UUID codigo) {
        jdbc.update("""
                INSERT INTO desafio_webauthn (sesion_id, operacion, opciones, codigo_id, vence)
                VALUES (?, ?, ?, ?, statement_timestamp() + INTERVAL '2 minutes')
                ON CONFLICT (sesion_id, operacion) DO UPDATE SET
                    opciones = EXCLUDED.opciones, codigo_id = EXCLUDED.codigo_id, vence = EXCLUDED.vence
                """, identidad.sesionId(), operacion.name(), serializar(opciones), codigo);
    }

    <T> Desafio<T> consumir(IdentidadSesion identidad, Operacion operacion, Class<T> tipo) {
        // Se ejecuta antes de la transacción que verifica WebAuthn para consumir también los intentos fallidos.
        return jdbc.query("""
                DELETE FROM desafio_webauthn
                WHERE sesion_id = ? AND operacion = ? AND vence > statement_timestamp()
                RETURNING opciones, codigo_id
                """, (fila, indice) -> new Desafio<>(deserializar(fila.getString("opciones"), tipo),
                fila.getObject("codigo_id", UUID.class)), identidad.sesionId(), operacion.name())
                .stream().findFirst().orElseThrow(() -> new AccessDeniedException("La verificación caducó. Inténtalo de nuevo."));
    }

    record Desafio<T>(T opciones, UUID codigo) {
    }

    private String serializar(Object opciones) {
        try (var salida = new ByteArrayOutputStream(); var objetos = new ObjectOutputStream(salida)) {
            objetos.writeObject(opciones);
            objetos.flush();
            return Base64.getEncoder().encodeToString(salida.toByteArray());
        } catch (IOException excepcion) {
            throw new IllegalStateException("No se pudo guardar el desafío WebAuthn.", excepcion);
        }
    }

    private <T> T deserializar(String contenido, Class<T> tipo) {
        try (var entrada = new ObjectInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(contenido)))) {
            entrada.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=32;maxrefs=1024;maxbytes=65536;java.base/*;org.springframework.security.web.webauthn.**;!*"));
            return tipo.cast(entrada.readObject());
        } catch (IOException | ClassNotFoundException | ClassCastException excepcion) {
            throw new IllegalStateException("No se pudo recuperar el desafío WebAuthn.", excepcion);
        }
    }
}
