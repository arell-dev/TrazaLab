package com.utp.trazalab.usuarios.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;

@Component
class AccesoWeb {
    private static final Logger REGISTRO = LoggerFactory.getLogger(AccesoWeb.class);
    private final SesionesAutenticadas sesiones;
    private final NavegadoresConfiables navegadores;

    AccesoWeb(SesionesAutenticadas sesiones, NavegadoresConfiables navegadores) {
        this.sesiones = sesiones;
        this.navegadores = navegadores;
    }

    void iniciar(HttpServletRequest solicitud, HttpServletResponse respuesta, Authentication autenticacion) throws IOException {
        try {
            var cuenta = (UsuarioDetailsService.CuentaContrasena) autenticacion.getPrincipal();
            var estado = sesiones.iniciar(cuenta, solicitud.getSession().getId(), solicitud.getHeader("User-Agent"), navegadores.obtener(solicitud));
            IdentidadSesion identidad = estado.identidad();
            guardarContexto(solicitud, respuesta, autenticar(identidad, estado.completa() ? estado.autoridad() : UsuarioDetailsService.PENDIENTE));
            REGISTRO.info("Contraseña verificada para usuario_id={}", identidad.usuarioId());
            respuesta.sendRedirect(solicitud.getContextPath() + (estado.completa() ? "/disponibilidad" : "/usuarios/verificar"));
        } catch (AccessDeniedException excepcion) {
            solicitud.getSession().invalidate();
            SecurityContextHolder.clearContext();
            rechazar(solicitud, respuesta);
        }
    }

    void rechazar(HttpServletRequest solicitud, HttpServletResponse respuesta) throws IOException {
        REGISTRO.info("Inicio de sesión por contraseña rechazado.");
        respuesta.sendRedirect(solicitud.getContextPath() + "/usuarios/login?error");
    }

    void cerrar(Authentication autenticacion) {
        if (autenticacion != null && autenticacion.getPrincipal() instanceof IdentidadSesion identidad) {
            sesiones.revocar(identidad.usuarioId(), identidad.sesionId());
            REGISTRO.info("Sesión cerrada para usuario_id={}", identidad.usuarioId());
        }
    }

    static Authentication autenticar(IdentidadSesion identidad, String autoridad) {
        return UsernamePasswordAuthenticationToken.authenticated(identidad, null, List.of(new SimpleGrantedAuthority(autoridad)));
    }

    static void guardarContexto(HttpServletRequest solicitud, HttpServletResponse respuesta, Authentication autenticacion) {
        var contexto = SecurityContextHolder.createEmptyContext();
        contexto.setAuthentication(autenticacion);
        SecurityContextHolder.setContext(contexto);
        new HttpSessionSecurityContextRepository().saveContext(contexto, solicitud, respuesta);
    }
}
