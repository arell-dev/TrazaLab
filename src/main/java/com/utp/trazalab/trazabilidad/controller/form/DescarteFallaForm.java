package com.utp.trazalab.trazabilidad.controller.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DescarteFallaForm(
        @NotBlank(message = "Describe la evidencia del descarte.")
        @Size(max = 1000, message = "La evidencia no puede superar 1000 caracteres.") String evidencia) {
}
