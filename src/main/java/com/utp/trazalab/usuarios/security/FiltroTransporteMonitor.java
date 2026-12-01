package com.utp.trazalab.usuarios.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

final class FiltroTransporteMonitor extends OncePerRequestFilter {
    private final boolean httpsObligatorio;

    FiltroTransporteMonitor(boolean httpsObligatorio) {
        this.httpsObligatorio = httpsObligatorio;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta, FilterChain cadena) throws ServletException, IOException {
        if (httpsObligatorio && !solicitud.isSecure()) {
            respuesta.sendError(HttpStatus.BAD_REQUEST.value(), "La API del monitor exige HTTPS.");
            return;
        }
        String metodo = solicitud.getMethod();
        if ("POST".equals(metodo) || "PUT".equals(metodo)) {
            long contenido = solicitud.getContentLengthLong();
            boolean lote = solicitud.getServletPath().equals("/api/v1/monitor/eventos");
            if (contenido > (lote ? 600_000 : 4_096)) {
                respuesta.sendError(HttpStatus.CONTENT_TOO_LARGE.value());
                return;
            }
            if (contenido < 0 && solicitud.getContentType() != null) {
                respuesta.sendError(HttpStatus.LENGTH_REQUIRED.value());
                return;
            }
        }
        cadena.doFilter(solicitud, respuesta);
    }
}
