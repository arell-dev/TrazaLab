package com.utp.trazalab.operacion;

import java.io.IOException;
import java.util.Set;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public final class FiltroActividad extends OncePerRequestFilter {
    public static final String FLUJO_MONITOR = "/monitoreo/en-vivo";
    private static final Set<String> TELEMETRIA = Set.of("/api/v1/monitor/senal", "/api/v1/monitor/eventos", "/api/v1/monitor/sesion/renovar");
    private static final Set<String> CONSULTAS_MONITOR = Set.of("/api/v1/monitor/identidad", "/api/v1/monitor/sesion/identidad", FLUJO_MONITOR);
    private final ControlActividad actividad;
    private final AuthenticationTrustResolver confianza = new AuthenticationTrustResolverImpl();

    public FiltroActividad(ControlActividad actividad) {
        this.actividad = actividad;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta, FilterChain cadena) throws ServletException, IOException {
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        String ruta = ruta(solicitud);

        if (esPasiva(solicitud)) {
            if (FLUJO_MONITOR.equals(ruta)) {
                if (actividad.drenajeVigente()) {
                    rechazarDuranteDrenaje(respuesta);
                    return;
                }
                cadena.doFilter(solicitud, respuesta);
                return;
            }

            if (!actividad.admitirSolicitudPasiva()) {
                rechazarDuranteDrenaje(respuesta);
                return;
            }
            try {
                cadena.doFilter(solicitud, respuesta);
            } finally {
                finalizar(solicitud, actividad::finalizarSolicitudPasiva);
            }
            return;
        }

        boolean publica = ruta.equals("/health") || ruta.equals("/db-health") || ruta.equals("/api/health") || ruta.equals("/api/temporizador") || ruta.equals("/favicon.ico") || ruta.startsWith("/css/") || ruta.startsWith("/js/") || ruta.startsWith("/images/") || ruta.startsWith("/webjars/");

        if (publica || autenticacion == null || !autenticacion.isAuthenticated() || confianza.isAnonymous(autenticacion)) {
            cadena.doFilter(solicitud, respuesta);
            return;
        }

        if (!actividad.admitirSolicitud()) {
            rechazarDuranteDrenaje(respuesta);
            return;
        }

        try {
            cadena.doFilter(solicitud, respuesta);
        } finally {
            finalizar(solicitud, actividad::finalizarSolicitud);
        }
    }

    public static boolean esPasiva(HttpServletRequest solicitud) {
        String ruta = ruta(solicitud);
        if ("POST".equals(solicitud.getMethod())) {
            return TELEMETRIA.contains(ruta);
        }
        if (!"GET".equals(solicitud.getMethod())) {
            return false;
        }
        return CONSULTAS_MONITOR.contains(ruta)
                || ruta.startsWith("/usuarios/seguridad/monitor/codigos/")
                || ruta.startsWith("/monitoreo/equipo/")
                || (ruta.equals("/disponibilidad/resultados") && "pasiva".equals(solicitud.getHeader("X-TrazaLab-Actualizacion")));
    }

    private static String ruta(HttpServletRequest solicitud) {
        return solicitud.getRequestURI().substring(solicitud.getContextPath().length());
    }

    private void rechazarDuranteDrenaje(HttpServletResponse respuesta) throws IOException {
        respuesta.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "El sistema se está preparando para apagarse. Inténtalo de nuevo más tarde.");
    }

    private void finalizar(HttpServletRequest solicitud, Runnable finalizar) {
        if (!solicitud.isAsyncStarted()) {
            finalizar.run();
            return;
        }

        try {
            AsyncContext contexto = solicitud.getAsyncContext();
            new SeguimientoSolicitudAsincrona(finalizar).adjuntar(contexto);
        } catch (IllegalStateException excepcion) {
            System.err.println("La solicitud asíncrona no confirmó su contexto; se conserva como activa.");
        }
    }
}
