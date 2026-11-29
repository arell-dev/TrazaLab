package com.utp.trazalab.trazabilidad.controller.form;

import com.utp.trazalab.trazabilidad.model.EstadoIncidencia;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record IncidenciaEdicionForm(
        @NotBlank(message = "Describe lo observado.")
        @Size(max = 500, message = "La descripción no puede superar 500 caracteres.") String descripcion,
        @NotNull(message = "Selecciona el estado de la incidencia.") EstadoIncidencia estado,
        Integer tipoFallaId,
        @Size(max = 160, message = "El detalle personalizado no puede superar 160 caracteres.") String detalleClasificacionPersonalizada) {
}
