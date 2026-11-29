package com.utp.trazalab.trazabilidad.model;

public enum ResultadoDiagnostico {
    EN_REVISION("En revisión"),
    SIN_FALLA_COMPROBADA("Sin falla comprobada"),
    FALLA_CONFIRMADA("Falla confirmada");

    private final String etiqueta;

    ResultadoDiagnostico(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
