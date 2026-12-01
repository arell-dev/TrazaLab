package com.utp.trazalab.usuarios.security;

import com.utp.trazalab.operacion.FiltroActividad;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class FiltroSesionAutenticada extends OncePerRequestFilter {
    private static final Set<String> PUBLICAS = Set.of("/health", "/db-health", "/api/health", "/api/temporizador", "/favicon.ico", "/error");
    private final SesionesAutenticadas sesiones;
    private final LimiteLogin limites;
    private final AccesoWeb acceso;

    FiltroSesionAutenticada(SesionesAutenticadas sesiones, LimiteLogin limites, AccesoWeb acceso) {
        this.sesiones = sesiones;
        this.limites = limites;
        this.acceso = acceso;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest solicitud) {
        String ruta = ruta(solicitud);
        return PUBLICAS.contains(ruta) || ruta.startsWith("/css/") || ruta.startsWith("/js/")
                || ruta.startsWith("/images/") || ruta.startsWith("/webjars/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta, FilterChain cadena) throws IOException, ServletException {
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion != null && autenticacion.getPrincipal() instanceof IdentidadSesion identidad) {
            var navegador = solicitud.getSession(false);
            var vigente = navegador == null ? java.util.Optional.<SesionesAutenticadas.Estado>empty()
                    : FiltroActividad.esPasiva(solicitud) ? sesiones.webPasiva(identidad, navegador.getId()) : sesiones.web(identidad, navegador.getId());
            if (vigente.isEmpty()) {
                if (navegador != null) {
                    navegador.invalidate();
                }
                SecurityContextHolder.clearContext();
            } else {
                SesionesAutenticadas.Estado estado = vigente.get();
                var contexto = SecurityContextHolder.createEmptyContext();
                contexto.setAuthentication(AccesoWeb.autenticar(estado.identidad(), estado.completa() ? estado.autoridad() : UsuarioDetailsService.PENDIENTE));
                SecurityContextHolder.setContext(contexto);
                if ("/usuarios/login".equals(ruta(solicitud)) || "/login".equals(ruta(solicitud))) {
                    respuesta.sendRedirect(solicitud.getContextPath() + (estado.completa() ? "/disponibilidad" : "/usuarios/verificar"));
                    return;
                }
            }
        }
        if ("POST".equals(solicitud.getMethod()) && "/usuarios/login".equals(ruta(solicitud))
                && !limites.admitir(solicitud.getParameter("username"), solicitud.getRemoteAddr())) {
            acceso.rechazar(solicitud, respuesta);
            return;
        }
        cadena.doFilter(solicitud, respuesta);
    }

    static String ruta(HttpServletRequest solicitud) {
        return solicitud.getRequestURI().substring(solicitud.getContextPath().length());
    }
}
