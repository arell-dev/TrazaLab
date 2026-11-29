package com.utp.trazalab.trazabilidad.controller.form;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DiagnosticoIncidenciaForm(
        @NotNull(message = "Selecciona la causa observada.") CausaIncidencia causa,
        @NotNull(message = "Selecciona el resultado del diagnóstico.") ResultadoDiagnostico resultado,
        @NotBlank(message = "Describe las comprobaciones realizadas.")
        @Size(max = 1000, message = "La evidencia no puede superar 1000 caracteres.") String evidencia,
        @Size(max = 1000, message = "La acción no puede superar 1000 caracteres.") String accion,
        Integer tipoFallaId,
        Integer fallaId) {
}
