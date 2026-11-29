package com.utp.trazalab.trazabilidad.model;

public enum EstadoVerificacionFalla {
    POR_VERIFICAR("Por verificar"),
    CONFIRMADA("Confirmada"),
    DESCARTADA("Descartada");

    private final String etiqueta;

    EstadoVerificacionFalla(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
