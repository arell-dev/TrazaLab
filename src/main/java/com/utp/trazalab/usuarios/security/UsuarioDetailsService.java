package com.utp.trazalab.usuarios.security;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class UsuarioDetailsService implements UserDetailsService {
    static final String PENDIENTE = "SEGUNDO_FACTOR_PENDIENTE";

    private final CuentasSeguridad cuentas;

    public UsuarioDetailsService(CuentasSeguridad cuentas) {
        this.cuentas = cuentas;
    }

    @Override
    public UserDetails loadUserByUsername(String correo) {
        return cuentas.porCorreo(correo).map(CuentaContrasena::new)
                .orElseThrow(() -> new UsernameNotFoundException("Correo o contraseña incorrectos."));
    }

    public static final class CuentaContrasena extends User {
        private final int usuarioId;
        private final long version;

        private CuentaContrasena(CuentasSeguridad.Cuenta cuenta) {
            super(cuenta.correo(), cuenta.hash(), List.of(new SimpleGrantedAuthority(PENDIENTE)));
            this.usuarioId = cuenta.usuarioId();
            this.version = cuenta.version();
        }

        public int usuarioId() {
            return usuarioId;
        }

        public long version() {
            return version;
        }
    }
}
