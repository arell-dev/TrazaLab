package com.utp.trazalab.exception;

public class ClasificacionIncidenciaInvalidaException extends IllegalArgumentException {
    public ClasificacionIncidenciaInvalidaException() {
        super("Selecciona una clasificación del catálogo.");
    }
}
