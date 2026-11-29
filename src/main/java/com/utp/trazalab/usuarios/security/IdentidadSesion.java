package com.utp.trazalab.usuarios.security;

import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record IdentidadSesion(UUID sesionId, int usuarioId, String correo) implements Principal, Serializable {
    @Override
    public String getName() {
        return correo;
    }

    public static Integer usuarioId(Authentication autenticacion) {
        if (autenticacion != null && autenticacion.getPrincipal() instanceof IdentidadSesion identidad) {
            return identidad.usuarioId();
        }
        if (autenticacion instanceof JwtAuthenticationToken jwt) {
            return Integer.valueOf(jwt.getToken().getSubject());
        }
        return null;
    }
}
