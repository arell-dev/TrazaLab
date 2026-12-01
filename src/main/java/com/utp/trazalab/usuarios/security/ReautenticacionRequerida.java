package com.utp.trazalab.usuarios.security;

import org.springframework.security.access.AccessDeniedException;

final class ReautenticacionRequerida extends AccessDeniedException {
    ReautenticacionRequerida() {
        super("Vuelve a verificar tu llave o passkey.");
    }
}
