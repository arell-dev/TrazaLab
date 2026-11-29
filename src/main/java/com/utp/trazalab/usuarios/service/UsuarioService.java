package com.utp.trazalab.usuarios.service;

import com.utp.trazalab.usuarios.model.Usuario;
import com.utp.trazalab.usuarios.repository.UsuarioRepository;
import com.utp.trazalab.usuarios.security.IdentidadSesion;
import com.utp.trazalab.usuarios.security.Permiso;
import java.util.Optional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsuarioService {
    private final UsuarioRepository usuarios;

    public UsuarioService(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscarPorId(Integer usuarioId) {
        return usuarios.findById(usuarioId);
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscarPorCorreo(String correo) {
        return usuarios.findByCorreoIgnoreCase(correo);
    }

    @Transactional(readOnly = true)
    public Usuario exigirCuentaAutorizada(Permiso permiso) {
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion == null || !autenticacion.isAuthenticated() || !permiso.permite(autenticacion)) {
            throw sinPermiso();
        }

        Integer usuarioId = IdentidadSesion.usuarioId(autenticacion);
        Optional<Usuario> cuenta = usuarioId == null
                ? buscarPorCorreo(autenticacion.getName())
                : buscarPorId(usuarioId);
        return cuenta
                .filter(usuario -> usuario.getCorreo().equalsIgnoreCase(autenticacion.getName()))
                .filter(usuario -> "activo".equalsIgnoreCase(usuario.getEstado()))
                .filter(usuario -> tienePermiso(autenticacion, usuario, permiso))
                .orElseThrow(UsuarioService::sinPermiso);
    }

    private boolean tienePermiso(Authentication autenticacion, Usuario usuario, Permiso permiso) {
        String autoridad = "ROLE_" + usuario.getRol().getNombre();
        return permiso.permite(autoridad) && autenticacion.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(autoridad::equals);
    }

    private static AccessDeniedException sinPermiso() {
        return new AccessDeniedException("La cuenta no tiene permiso para esta operación.");
    }
}
