package com.utp.trazalab.trazabilidad.controller.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ArchivoIncidenciaForm(
        @NotBlank(message = "Indica el motivo del archivo.")
        @Size(max = 500, message = "El motivo no puede superar 500 caracteres.") String motivo) {
}
