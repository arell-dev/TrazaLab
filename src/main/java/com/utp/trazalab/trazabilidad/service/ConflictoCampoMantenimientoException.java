package com.utp.trazalab.trazabilidad.service;

import com.utp.trazalab.exception.ConflictoNegocioException;

public class ConflictoCampoMantenimientoException extends ConflictoNegocioException {
    private final String campo;

    public ConflictoCampoMantenimientoException(String campo, String mensaje) {
        super(mensaje);
        this.campo = campo;
    }

    public String getCampo() {
        return campo;
    }
}
