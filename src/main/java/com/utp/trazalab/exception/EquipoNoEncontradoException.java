package com.utp.trazalab.exception;

public class EquipoNoEncontradoException extends RecursoNoEncontradoException {
    public EquipoNoEncontradoException() {
        super("No existe una computadora con ese código QR.");
    }
}
