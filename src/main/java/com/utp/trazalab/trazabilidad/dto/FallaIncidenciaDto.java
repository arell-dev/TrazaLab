package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.EstadoVerificacionFalla;
import java.time.Instant;

public record FallaIncidenciaDto(Integer id, String tipoFalla, String descripcion, EstadoVerificacionFalla estado, String evidencia, String verificadaPor, Instant fechaVerificacion) {
}
