package com.utp.trazalab.monitor;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;

public record MonitorPrincipal(UUID instalacionId, int computadoraId, Integer usuarioId, String accesoHash) implements OAuth2AuthenticatedPrincipal {
    public static final String INSTALACION = "MONITOR_INSTALACION";
    public static final String TECNICO = "MONITOR_TECNICO";

    @Override
    public Map<String, Object> getAttributes() {
        return Map.of("sub", getName());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(usuarioId == null ? INSTALACION : TECNICO));
    }

    @Override
    public String getName() {
        return usuarioId == null ? instalacionId.toString() : usuarioId.toString();
    }
}
