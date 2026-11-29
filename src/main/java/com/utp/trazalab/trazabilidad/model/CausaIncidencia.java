package com.utp.trazalab.trazabilidad.model;

public enum CausaIncidencia {
    ACCION_HUMANA("Acción humana"),
    FALTA_MANTENIMIENTO("Falta de mantenimiento"),
    SISTEMA_CONFIGURACION("Sistema o configuración"),
    COMPONENTE("Componente"),
    POR_DETERMINAR("Por determinar");

    private final String etiqueta;

    CausaIncidencia(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
